package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptCodecTest {
    private fun segment(index: Int, firstWord: Int, start: Long, vararg words: String) = TranscriptSegment(
        index = index,
        startMs = start,
        endMs = start + 1_000,
        words = words.mapIndexed { i, w -> TranscriptWord(firstWord + i, w, start + i * 200L, index) },
    )

    @Test
    fun roundTripsSegments() {
        val segments = listOf(segment(0, 0, 0, "Welcome", "back."), segment(1, 2, 1_500, "Let's", "go!"))
        val decoded = TranscriptCodec.decode(segments.map { TranscriptCodec.encode(it) }.asSequence())
        assertEquals(segments, decoded)
    }

    @Test
    fun stopsAtTruncatedLastLine() {
        val good = TranscriptCodec.encode(segment(0, 0, 0, "hello"))
        val truncated = TranscriptCodec.encode(segment(1, 1, 2_000, "world")).dropLast(5)
        val decoded = TranscriptCodec.decode(sequenceOf(good, truncated))
        assertEquals(1, decoded.size)
    }

    @Test
    fun quotesAndUnicodeSurvive() {
        val s = segment(0, 0, 0, "\"quoted\"", "café", "日本語")
        assertEquals(listOf(s), TranscriptCodec.decode(sequenceOf(TranscriptCodec.encode(s))))
    }

    @Test
    fun speakerRoundTripsAndOldLinesHaveNone() {
        val withSpeaker = segment(0, 0, 0, "Hello").copy(speaker = "Linda")
        val line = TranscriptCodec.encode(withSpeaker)
        assertEquals(listOf(withSpeaker), TranscriptCodec.decode(sequenceOf(line)))

        val old = """{"i":0,"s":0,"e":900,"w":[["Hi",0]]}"""
        assertEquals(null, TranscriptCodec.decode(sequenceOf(old)).single().speaker)
        assertEquals(false, TranscriptCodec.encode(segment(0, 0, 0, "Hi")).contains("sp"))
    }
}
