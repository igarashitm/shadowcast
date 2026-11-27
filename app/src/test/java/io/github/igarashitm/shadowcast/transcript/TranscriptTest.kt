package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptTest {
    private val words = listOf(0L, 600L, 1000L, 1450L)
        .mapIndexed { i, start -> TranscriptWord(i, "w$i", start, segmentIndex = 0) }

    @Test
    fun emptyTranscriptHasNoActiveWord() {
        assertEquals(-1, activeWordIndex(emptyList(), 500L))
    }

    @Test
    fun positionBeforeFirstWord() {
        val delayed = words.map { it.copy(startMs = it.startMs + 100L) }
        assertEquals(-1, activeWordIndex(delayed, 50L))
    }

    @Test
    fun exactStartSelectsThatWord() {
        assertEquals(1, activeWordIndex(words, 600L))
    }

    @Test
    fun betweenWordsSelectsEarlierWord() {
        assertEquals(2, activeWordIndex(words, 1200L))
    }

    @Test
    fun pastLastWordSelectsLastWord() {
        assertEquals(3, activeWordIndex(words, 99_000L))
    }

    @Test
    fun activeSegmentFollowsSegmentStarts() {
        val segments = listOf(0L, 3_000L, 7_000L).mapIndexed { i, start ->
            TranscriptSegment(i, start, start + 2_500, emptyList())
        }
        assertEquals(-1, activeSegmentIndex(emptyList(), 100))
        assertEquals(0, activeSegmentIndex(segments, 2_999))
        assertEquals(1, activeSegmentIndex(segments, 3_000))
        assertEquals(2, activeSegmentIndex(segments, 60_000))
    }
}
