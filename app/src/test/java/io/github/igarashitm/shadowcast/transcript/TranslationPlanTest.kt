package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranslationPlanTest {
    private fun segment(index: Int, vararg words: String) = TranscriptSegment(
        index,
        index * 1_000L,
        index * 1_000L + 900,
        words.mapIndexed { i, w -> TranscriptWord(index * 10 + i, w, index * 1_000L + i * 100, index) },
    )

    private val segments = listOf(segment(0, "Hello"), segment(1), segment(2, "Good", "morning"), segment(3, "Bye"))

    @Test
    fun startsFromThePlayingPhraseThenWrapsAround() {
        assertEquals(2, TranslationPlan.next(segments, emptySet(), fromIndex = 2))
        assertEquals(3, TranslationPlan.next(segments, setOf(2), fromIndex = 2))
        assertEquals(0, TranslationPlan.next(segments, setOf(2, 3), fromIndex = 2))
    }

    @Test
    fun skipsPhrasesWithoutWords() {
        assertEquals(2, TranslationPlan.next(segments, setOf(0), fromIndex = 1))
        assertNull(TranslationPlan.next(segments, setOf(0, 2, 3), fromIndex = 0))
    }

    @Test
    fun clampsTheStart() {
        assertEquals(0, TranslationPlan.next(segments, emptySet(), fromIndex = -1))
        assertEquals(3, TranslationPlan.next(segments, emptySet(), fromIndex = 99))
        assertNull(TranslationPlan.next(emptyList(), emptySet(), fromIndex = 0))
    }

    @Test
    fun joinsWordsForTranslation() {
        assertEquals("Good morning", TranslationPlan.text(segments[2]))
    }
}
