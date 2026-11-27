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
}
