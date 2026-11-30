package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptFollowTest {
    private val line = 30f

    private fun scroll(top: Float) = TranscriptFollow.scrollBy(top, top + line, 100f, 1000f, line)

    @Test
    fun aWordWellInsideTheViewportStaysPut() {
        assertNull(scroll(500f))
        assertNull("just above the two-line margin", scroll(1000f - 3 * line))
    }

    @Test
    fun nearingTheBottomPutsTheLineAThirdOfTheWayDown() {
        val by = scroll(1000f - 2 * line + 1f)
        assertEquals(1000f - 2 * line + 1f - 400f, by)
    }

    @Test
    fun aWordPartlyBehindTheBottomEdgeIsBroughtBack() {
        assertEquals(990f - 400f, scroll(990f))
    }

    @Test
    fun aWordPartlyAboveTheTopScrollsBackDown() {
        assertEquals(80f - 400f, scroll(80f))
    }

    @Test
    fun aWordOutOfViewIsLeftAloneWhileTheUserReadsElsewhere() {
        assertNull(scroll(1500f))
        assertNull(scroll(0f))
    }

    @Test
    fun afterScrollingTheNextWordsOnTheLineDontScrollAgain() {
        val top = 1000f - line
        val by = scroll(top) ?: error("should scroll")
        assertNull(scroll(top - by))
    }

    @Test
    fun aTinyViewportDoesNotJitter() {
        val target = 100f + 90f / 3
        assertNull(TranscriptFollow.scrollBy(target, target + line, 100f, 190f, line))
    }

    @Test
    fun phrasesTallerThanTheViewportDontFit() {
        assertTrue(TranscriptFollow.fits(0f, 900f, 100f, 1000f))
        assertFalse(TranscriptFollow.fits(0f, 901f, 100f, 1000f))
    }
}
