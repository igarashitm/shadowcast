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

    @Test
    fun theTranslatorGetsTheCleanedTextButThePhraseStaysAsSpoken() {
        val words = "It was, like, huge.".split(" ").mapIndexed { i, w -> TranscriptWord(i, w, i * 300L, 0) }
        val segment = TranscriptSegment(0, 0, 2_000, words)
        assertEquals("It was huge.", TranslationPlan.input(segment, "en"))
        assertEquals("It was, like, huge.", TranslationPlan.text(segment))
        assertEquals("It was, like, huge.", segment.words.joinToString(" ") { it.text })
    }

    @Test
    fun theInputReportCountsAndShowsTheCleanedPhrases() {
        fun phrase(i: Int, text: String) = TranscriptSegment(
            i,
            i * 1_000L,
            i * 1_000L + 900,
            text.split(" ").mapIndexed { w, t ->
                TranscriptWord(i * 10 + w, t, i * 1_000L, i)
            },
        )
        val report = TranslationPlan.inputReport(
            listOf(phrase(0, "I like it."), phrase(1, "Um, it was, like, huge.")),
            "en",
        )
        assertEquals(
            "Translation input: 1 of 2 phrases cleaned before translating\n  before: Um, it was, like, huge.\n  after:  It was huge.",
            report,
        )
    }
}
