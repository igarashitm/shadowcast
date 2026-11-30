package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WordSelectionTest {
    @Test
    fun dragSelectsFromAnchorInEitherDirection() {
        val s = WordSelection.start(10)
        assertEquals(10..13, s.dragTo(13).range)
        assertEquals(7..10, s.dragTo(7).range)
        assertEquals(10..10, s.dragTo(13).dragTo(10).range)
        assertEquals(10, s.dragTo(7).anchor)
    }

    @Test
    fun dragIsLimitedToMaxWords() {
        val s = WordSelection.start(100)
        assertEquals(100..119, s.dragTo(500).range)
        assertEquals(81..100, s.dragTo(0).range)
        assertEquals(WordSelection.MAX_WORDS, s.dragTo(500).range.count())
    }

    private val boxes = listOf(
        WordBox(0, 0f, 0f, 40f, 20f),
        WordBox(1, 50f, 0f, 90f, 20f),
        WordBox(2, 0f, 30f, 60f, 50f),
    )

    @Test
    fun findsWordUnderFinger() {
        assertEquals(1, wordAt(boxes, 60f, 10f))
        assertEquals(2, wordAt(boxes, 10f, 40f))
    }

    @Test
    fun gapsSnapToNearestWordOnClosestLine() {
        assertEquals(0, wordAt(boxes, 44f, 10f))
        assertEquals(1, wordAt(boxes, 200f, 10f))
        assertEquals(2, wordAt(boxes, 100f, 26f))
        assertEquals(2, wordAt(boxes, 30f, 60f))
    }

    @Test
    fun farAwayOrNoWords() {
        assertNull(wordAt(boxes, 10f, 500f))
        assertNull(wordAt(emptyList(), 0f, 0f))
    }
}
