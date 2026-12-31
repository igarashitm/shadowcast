package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport.EngineRun
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport.PhraseTiming
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport.Reference
import io.github.igarashitm.shadowcast.transcript.TimedWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReferenceAlignmentTest {
    /** An hour-long transcript in miniature: distinct words, one every 500 ms. */
    private val transcript = (0 until 600).map { TimedWord("word$it", it * 500L) }

    private val ad = (0 until 40).joinToString(" ") { "buy$it" }

    /** Phrases of ten words each from [words], starting at [startMs] in the audio. */
    private fun phrases(words: List<String>, startMs: Long): List<PhraseTiming> =
        words.chunked(10).mapIndexed { i, chunk ->
            PhraseTiming(5_000, 500, chunk.joinToString(" "), startMs = startMs + i * 5_000L)
        }

    private fun spoken(range: IntRange) = range.map { "word$it" }

    private fun run(phrases: List<PhraseTiming>, engine: String = "engine") =
        EngineRun(engine, null, null, phrases, phrases.joinToString(" ") { it.text }, null)

    private fun report(vararg runs: EngineRun) =
        AsrBenchmarkReport("episode", 300_000, Reference.Transcript(transcript), runs.toList(), "device")

    @Test
    fun anAdInsertedAtTheStartIsLeftOutOfTheReference() {
        val withAd = listOf(PhraseTiming(60_000, 3_000, ad, startMs = 0)) + phrases(spoken(0..119), startMs = 60_000)
        val report = report(run(withAd))

        val span = report.span!!
        assertEquals(0, span.first)
        assertEquals(119, span.last)
        assertEquals(-60_000L, span.offsetMs)
        val wer = report.werOf(report.runs.single())!!
        assertEquals(WordErrorRate(0, 0, 40, 120), wer)
        assertEquals(40, report.unmatchedOf(report.runs.single()))
        val text = report.format()
        assertTrue(
            text,
            text.contains("Reference: publisher transcript, aligned by text (span 0:00–0:59, offset -60 s), 120 words"),
        )
        assertTrue(text, text.contains("Unmatched output (likely ads/intro): 40 words"))
    }

    @Test
    fun theRateWithoutUnmatchedIsShownOnlyWhenThereIsSome() {
        val withAd = listOf(PhraseTiming(60_000, 3_000, ad, startMs = 0)) + phrases(spoken(0..119), startMs = 60_000)
        val clean = phrases(spoken(0..119), startMs = 0)

        val lines = report(run(withAd, "a"), run(clean, "b")).format().lines()
        assertTrue(lines.any { it.endsWith("WER (S/D/I) | WER without unmatched") })
        assertTrue(lines.any { it.startsWith("a | ") && it.endsWith("33.3% (0/0/40) | 0.0%") })
        assertTrue(lines.any { it.startsWith("b | ") && it.endsWith("0.0% (0/0/0) | 0.0%") })
        assertFalse(report(run(clean)).format().contains("without unmatched"))
    }

    @Test
    fun aSavedTranscriptIsNamedAndItsTimesDontMatter() {
        val spoken = listOf(run(phrases(spoken(200..319), startMs = 600_000)))
        val asPublished = AsrBenchmarkReport("e", 1, Reference.Transcript(transcript, saved = true), spoken, "d")
        val synced = transcript.map { it.copy(startMs = it.startMs + 90_000) }
        val afterAnAd = AsrBenchmarkReport("e", 1, Reference.Transcript(synced, saved = true), spoken, "d")

        assertTrue(asPublished.format().contains("Reference: saved publisher transcript, aligned by text"))
        assertEquals(this.spoken(200..319).joinToString(" "), asPublished.referenceText)
        assertEquals(asPublished.referenceText, afterAnAd.referenceText)
    }

    @Test
    fun anAdInTheMiddleCountsAsInsertionsOnly() {
        val middle =
            phrases(spoken(200..279), 0) +
                PhraseTiming(30_000, 900, ad.split(" ").take(30).joinToString(" "), startMs = 40_000) +
                phrases(spoken(280..359), 70_000)
        val report = report(run(middle))

        assertEquals(200, report.span!!.first)
        assertEquals(359, report.span!!.last)
        assertEquals(100_000L, report.span!!.offsetMs)
        assertEquals(WordErrorRate(0, 0, 30, 160), report.werOf(report.runs.single()))
        assertEquals(30, report.unmatchedOf(report.runs.single()))
    }

    @Test
    fun withoutAnAdTheWerIsTheSameAsScoringDirectly() {
        val heard = spoken(0..99).toMutableList().apply {
            this[10] = "misheard"
            removeAt(50)
        }
        val report = report(run(phrases(heard, 0)))
        val direct = WordErrorRate.of(transcript.take(100).joinToString(" ") { it.text }, heard.joinToString(" "))

        assertEquals(direct, report.werOf(report.runs.single()))
        assertEquals(0, report.unmatchedOf(report.runs.single()))
        assertEquals(0L, report.span!!.offsetMs)
    }

    @Test
    fun everyEngineIsScoredAgainstTheSameSpan() {
        val late = run(phrases(spoken(10..90), 5_000), "late starter")
        val early = run(phrases(spoken(0..80), 0), "early stopper")
        val report = report(late, early)

        assertEquals(0, report.span!!.first)
        assertEquals(90, report.span!!.last)
        assertEquals(10, report.werOf(late)!!.deletions)
        assertEquals(10, report.werOf(early)!!.deletions)
    }

    @Test
    fun outputThatMatchesNothingGivesNoReference() {
        val report = report(run(listOf(PhraseTiming(60_000, 3_000, ad, startMs = 0))))

        assertNull(report.span)
        assertNull(report.werOf(report.runs.single()))
        assertTrue(report.format().contains("no part of it matched the outputs"))
        assertNull(ReferenceAlignment.span(listOf(TimedWord("hi", 0)), emptyList()))
    }

    @Test
    fun commonPhrasesAreNotAnchors() {
        val repetitive = (0 until 50).flatMap {
            listOf(
                TimedWord("you", it * 1_000L),
                TimedWord("know", it * 1_000L),
                TimedWord(
                    "right",
                    it * 1_000L,
                ),
            )
        }
        assertNull(
            ReferenceAlignment.span(
                repetitive,
                listOf(
                    ReferenceAlignment.words(
                        phrases(
                            List(30) {
                                "you know right"
                            },
                            0,
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    fun anUntimedTranscriptIsAlignedByWordsAndMatchedAudio() {
        val untimed = transcript.map { it.text }
        val withAd = listOf(PhraseTiming(60_000, 3_000, ad, startMs = 0)) + phrases(spoken(100..219), startMs = 60_000)
        val report = AsrBenchmarkReport("episode", 300_000, Reference.Untimed(untimed), listOf(run(withAd)), "device")

        val span = report.span!!
        assertEquals(100, span.first)
        assertEquals(219, span.last)
        assertNull(span.offsetMs)
        assertEquals(60_000L, span.audioStartMs)
        assertEquals(WordErrorRate(0, 0, 40, 120), report.werOf(report.runs.single()))
        val text = report.format()
        assertTrue(
            text,
            text.contains(
                "Reference: publisher transcript (untimed), aligned by text (words 101–220, matched audio 1:00–1:55), 120 words",
            ),
        )
        val nothing =
            AsrBenchmarkReport("e", 1, Reference.Untimed(untimed), listOf(run(listOf(PhraseTiming(1, 1, ad)))), "d")
        assertTrue(nothing.format().contains("publisher transcript (untimed), but no part of it matched"))
    }
}
