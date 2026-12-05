package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptViewTest {
    private val segments = listOf(1_000L, 4_000L, 9_000L).mapIndexed { i, start ->
        TranscriptSegment(
            i,
            start,
            start + 2_000,
            listOf(TranscriptWord(i * 2, "a$i", start, i), TranscriptWord(i * 2 + 1, "b$i", start + 1_000, i)),
        )
    }
    private val words = segments.flatMap { it.words }

    private fun view(positionMs: Long, playing: Boolean = true, selecting: Boolean = false, hold: Boolean = false) =
        TranscriptView.of(segments, words, positionMs, playing, selecting, hold)

    @Test
    fun marksThePhraseAndWordBeingSpoken() {
        val view = view(4_500)
        assertEquals(1, view.activeSegment)
        assertEquals(2, view.activeWord)
        assertEquals("the phrases before it are heard", 1, view.firstUnheard)
        assertEquals(1, view.openAt)
    }

    @Test
    fun aGapBetweenPhrasesMarksNothingButOpensAtThePhraseBefore() {
        val view = view(7_000)
        assertEquals(-1, view.activeSegment)
        assertEquals(-1, view.activeWord)
        assertEquals(1, view.openAt)
    }

    @Test
    fun followsOnlyWhilePlayingWithoutASelection() {
        assertTrue(view(4_500).follow)
        assertFalse("paused", view(4_500, playing = false).follow)
        assertFalse("selecting for a lookup", view(4_500, selecting = true).follow)
    }

    @Test
    fun aHeldHighlightMarksDimsAndFollowsNothing() {
        val view = view(9_500, hold = true)
        assertEquals(-1, view.activeSegment)
        assertEquals(-1, view.activeWord)
        assertEquals("nothing heard", 0, view.firstUnheard)
        assertEquals("waits to open", -1, view.openAt)
        assertFalse(view.follow)
    }

    @Test
    fun noPhrasesYetWaitsToOpen() {
        assertEquals(-1, TranscriptView.of(emptyList(), emptyList(), 5_000, true, false, false).openAt)
    }
}
