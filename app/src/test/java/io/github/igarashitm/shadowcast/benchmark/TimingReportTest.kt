package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimingReportTest {
    private val truth = GroundTruth.parse(
        """
        {
          "durationMs": 20000,
          "sentences": [
            { "index": 0, "speaker": "host", "text": "Welcome back to the show.", "startMs": 6000, "endMs": 9000 },
            { "index": 1, "speaker": "guest", "text": "Thanks for having me.", "startMs": 10000, "endMs": 12000 },
            { "index": 2, "speaker": "host", "text": "Let's begin.", "startMs": 13000, "endMs": 14000 }
          ],
          "music": [
            { "kind": "intro", "startMs": 0, "endMs": 6000 },
            { "kind": "outro", "startMs": 15000, "endMs": 20000 }
          ]
        }
        """.trimIndent(),
    )

    private fun segment(index: Int, vararg words: Pair<String, Long>) = TranscriptSegment(
        index = index,
        startMs = words.first().second,
        endMs = words.last().second + 500,
        words = words.mapIndexed { i, (text, start) -> TranscriptWord(index * 10 + i, text, start, index) },
    )

    @Test
    fun parsesGroundTruth() {
        assertEquals(3, truth.sentences.size)
        assertEquals("intro", truth.music.first().kind)
        assertEquals(10_000L, truth.sentences[1].startMs)
    }

    @Test
    fun measuresOnsetErrorsAndMisses() {
        val segments = listOf(
            // Highlight ran ahead into the intro music by 2 s.
            segment(0, "Welcome" to 4_000, "back" to 6_500, "to" to 7_000, "the" to 7_500, "show" to 8_000),
            // On time, slightly late.
            segment(1, "Thanks" to 10_150, "for" to 10_600, "having" to 11_000, "me" to 11_500),
            // Sentence 2 dropped entirely.
        )
        val result = TimingReport.compute(truth, segments)

        assertEquals(-2_000L, result.sentences[0].onsetErrorMs)
        assertEquals(150L, result.sentences[1].onsetErrorMs)
        assertNull(result.sentences[2].onsetErrorMs)
        assertEquals(1, result.missed)
        assertEquals(1, result.wordsInMusic)
        assertEquals(2_000L, result.maxAbsErrorMs)
        assertTrue(result.format().contains("missed 1"))
    }

    @Test
    fun scoresSpeakerLabelsAgainstTheTruth() {
        val segments = listOf(
            segment(0, "Welcome" to 6_000, "back" to 6_400).copy(speaker = "Speaker 1"),
            segment(1, "Thanks" to 10_000, "for" to 10_300).copy(speaker = "Speaker 2"),
            segment(2, "Let's" to 13_000).copy(speaker = "Speaker 2"),
        )
        val result = TimingReport.compute(truth, segments)

        assertEquals(listOf("Speaker 1", "Speaker 2", "Speaker 2"), result.sentences.map { it.speaker })
        assertEquals(2.0 / 3, checkNotNull(result.speakerAccuracy), 1e-9)
        assertTrue(result.format().endsWith("speakers right 67%"))
        assertNull(TimingReport.compute(truth, segments.map { it.copy(speaker = null) }).speakerAccuracy)
    }
}
