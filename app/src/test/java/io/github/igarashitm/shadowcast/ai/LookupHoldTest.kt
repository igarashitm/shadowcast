package io.github.igarashitm.shadowcast.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who gets the memory between two lookups during a transcription (#93). */
class LookupHoldTest {
    private var now = 1_000_000L
    private val hold = LookupHold { now }

    @Test
    fun aTranscriptionWaitsWhileTheCardIsOpenAndAFewSecondsAfter() {
        assertFalse("no card yet", hold.holds())
        hold.cardOpen(true)
        now += 50_000
        assertTrue(hold.holds())
        hold.cardOpen(false)
        now += LookupHold.AFTER_CLOSE_MS - 1
        assertTrue("for the next word", hold.holds())
        now += 1
        assertFalse(hold.holds())
    }

    @Test
    fun playbackComesFirstOnceItIsCloseToTheEndOfTheTranscript() {
        hold.cardOpen(true)
        var lead = LookupHold.MIN_LEAD_MS
        hold.leadMs = { lead }
        assertTrue(hold.holds())
        lead--
        assertFalse(hold.holds())
    }

    @Test
    fun theLeadIsInPlayingTime() {
        assertEquals(40_000L, LookupHold.lead(transcribedMs = 100_000, positionMs = 40_000, speed = 1.5f))
    }
}
