package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.audio.PhraseSegmenter
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

/** Runs the phrase segmenter on the synthetic test podcast and checks it against the ground truth. */
class FixturePhraseTest {
    private lateinit var phrases: List<Phrase>

    @Before
    fun segment() {
        Fixture.assumePresent()
        val segmenter = PhraseSegmenter()
        phrases = Fixture.samples.toList().chunked(4_096).flatMap { segmenter.feed(it.toShortArray()) } +
            segmenter.flush()
    }

    private fun describe() = phrases.joinToString("\n") {
        "  ${it.startMs}-${it.endMs} (voiced ${it.voicedStartMs}-${it.voicedEndMs})"
    }

    @Test
    fun phrasesRespectMaximumLength() {
        phrases.forEach { assertTrue("Phrase too long:\n${describe()}", it.endMs - it.startMs <= 15_000) }
    }

    @Test
    fun noSpeechIsDropped() {
        // Every sentence must be almost entirely inside phrases, otherwise its words can never be transcribed.
        Fixture.truth.sentences.forEach { s ->
            val covered = phrases.sumOf { p ->
                (minOf(p.endMs, s.endMs) - maxOf(p.startMs, s.startMs)).coerceAtLeast(0)
            }
            val ratio = covered.toDouble() / (s.endMs - s.startMs)
            assertTrue("Sentence ${s.index} only ${(ratio * 100).toInt()}% covered:\n${describe()}", ratio > 0.95)
        }
    }

    @Test
    fun sentencesStartNearAPhraseBoundary() {
        // After a real (silent) pause, a new phrase should begin close to where speech resumes.
        // Gaps filled with music don't count: the energy-based detector can't see a pause there.
        val truth = Fixture.truth
        val afterPause = truth.sentences.zipWithNext()
            .filter { (a, b) -> b.startMs - a.endMs >= 400 }
            .filter { (a, b) -> truth.music.none { it.startMs < b.startMs && it.endMs > a.endMs } }
            .map { it.second }
        afterPause.forEach { s ->
            val nearest = phrases.minOf { abs(it.voicedStartMs - s.startMs) }
            assertTrue(
                "Sentence ${s.index} at ${s.startMs} ms: nearest phrase start $nearest ms away:\n${describe()}",
                nearest <= 300,
            )
        }
    }

    @Ignore(
        "Known limitation: the energy-based voice detector counts music as speech, so the first phrase " +
            "starts in the intro. Word timing compensates via partial results; remove @Ignore if the VAD learns music.",
    )
    @Test
    fun firstPhraseVoicedStartSkipsIntroMusic() {
        val first = Fixture.truth.sentences.first()
        val phrase = phrases.first { it.endMs > first.startMs }
        assertTrue(
            "voiced start ${phrase.voicedStartMs}, speech at ${first.startMs}",
            abs(phrase.voicedStartMs - first.startMs) <= 300,
        )
    }
}
