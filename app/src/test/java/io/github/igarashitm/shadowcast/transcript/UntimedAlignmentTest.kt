package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UntimedAlignmentTest {
    /** 600 distinct words in sentences of 12, in paragraphs of 60 alternating between two speakers. */
    private val words = (0 until 600).map { if (it % 12 == 11) "word$it." else "word$it" }
    private val paragraphs = words.chunked(60).mapIndexed { i, chunk ->
        TranscriptParagraph(if (i % 2 == 0) "Linda" else "Sam", chunk.joinToString(" "))
    }

    /** What recognition heard: [heard] words at 400 ms each after [leadMs], in phrases of ten. */
    private fun recognized(heard: List<String>, leadMs: Long = 0): List<TranscriptSegment> =
        heard.chunked(10).mapIndexed { s, chunk ->
            val start = leadMs + s * 4_000L
            TranscriptSegment(
                s,
                start,
                start + 4_000,
                chunk.mapIndexed { i, w ->
                    TranscriptWord(
                        s * 10 + i,
                        w,
                        start + i * 400L,
                        s,
                    )
                },
            )
        }

    /** The recognized time of publisher word [i] when every word was heard: 400 ms apart. */
    private fun at(i: Int) = i * 400L

    @Test
    fun droppedWordsAppearWithInterpolatedTimes() {
        val heard = words.filterIndexed { i, _ -> i % 7 != 3 && i !in 200..214 }
        val timed = UntimedAlignment.align(paragraphs, recognized(heard)) as UntimedAlignment.Result.Timed

        val all = timed.segments.flatMap { it.words }
        assertEquals(words, all.map { it.text })
        assertTrue(all.zipWithNext().all { (a, b) -> a.startMs <= b.startMs })
        val before = all[199].startMs
        val after = all[215].startMs
        assertTrue(all.subList(200, 215).all { it.startMs in before..after })
        assertTrue(timed.matchedShare > 0.8)
        assertTrue(timed.ads.isEmpty())
    }

    @Test
    fun matchedWordsTakeTheRecognizedTimes() {
        val timed = UntimedAlignment.align(paragraphs, recognized(words)) as UntimedAlignment.Result.Timed
        val all = timed.segments.flatMap { it.words }

        assertEquals(at(0), all[0].startMs)
        assertEquals(at(321), all[321].startMs)
        assertEquals(1.0, timed.matchedShare, 0.0)
    }

    @Test
    fun anInsertedAdIsMarkedAndShiftsNothingElse() {
        val ad = (0 until 30).map { "buy$it" }
        val timed = UntimedAlignment.align(paragraphs, recognized(ad + words)) as UntimedAlignment.Result.Timed

        assertEquals(listOf(AdSpan(0, 12_000)), timed.ads)
        assertEquals(12_000L, timed.segments.first().words.first().startMs)
        assertEquals(12_000L + at(450), timed.segments.flatMap { it.words }[450].startMs)
    }

    @Test
    fun phrasesFollowParagraphsSentencesAndSpeakers() {
        val timed = UntimedAlignment.align(paragraphs, recognized(words)) as UntimedAlignment.Result.Timed

        assertEquals(50, timed.segments.size)
        assertTrue(timed.segments.all { it.words.size == 12 && it.words.last().text.endsWith(".") })
        assertEquals(
            listOf("Linda", "Linda", "Linda", "Linda", "Linda", "Sam"),
            timed.segments.take(6).map {
                it.speaker
            },
        )
        assertEquals((0 until 50).toList(), timed.segments.map { it.index })
        assertEquals(timed.segments[1].startMs, timed.segments[0].endMs)
        assertTrue(timed.segments.flatMap { s -> s.words.map { it.segmentIndex == s.index } }.all { it })
    }

    @Test
    fun audioOfAnotherEpisodeFails() {
        val other = (0 until 600).map { "other$it" }
        val result = UntimedAlignment.align(paragraphs, recognized(other))

        assertTrue(result is UntimedAlignment.Result.Failed)
        assertTrue((result as UntimedAlignment.Result.Failed).reason.contains("passages"))
    }

    @Test
    fun tooLittleOverlapFails() {
        val result = UntimedAlignment.align(paragraphs, recognized(words.take(120)))
        assertTrue(result is UntimedAlignment.Result.Failed)
        assertTrue((result as UntimedAlignment.Result.Failed).reason.contains("%"))
    }
}
