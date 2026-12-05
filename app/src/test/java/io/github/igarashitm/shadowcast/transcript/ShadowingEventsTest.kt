package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShadowingEventsTest {
    @Test
    fun withNothingExpectedEveryEventIsTheUsers() {
        val own = OwnPlayerActions()

        assertFalse(own.isOwnPlayWhenReady(false))
        assertFalse(own.isOwnPlayWhenReady(true))
        assertFalse(own.isOwnSeek(1_000))
    }

    @Test
    fun theExpectedPauseIsOwnOnceAndThenTheUserPausesAgain() {
        val own = OwnPlayerActions()
        own.pausing()

        assertFalse("a play isn't the pause it expects", own.isOwnPlayWhenReady(true))
        assertTrue(own.isOwnPlayWhenReady(false))
        assertFalse("the user's next pause", own.isOwnPlayWhenReady(false))
    }

    @Test
    fun theExpectedPlayIsOwnOnce() {
        val own = OwnPlayerActions()
        own.playing()

        assertFalse("the user pausing first", own.isOwnPlayWhenReady(false))
        assertTrue(own.isOwnPlayWhenReady(true))
        assertFalse(own.isOwnPlayWhenReady(true))
    }

    @Test
    fun aReplayIsOwnWhenItLandsWithinTheTolerance() {
        val own = OwnPlayerActions(seekToleranceMs = 50)
        own.seeking(12_000)

        assertFalse("the user seeking elsewhere", own.isOwnSeek(30_000))
        assertFalse("just outside the tolerance", own.isOwnSeek(12_050))
        assertTrue(own.isOwnSeek(12_049))
        assertFalse("only once", own.isOwnSeek(12_000))

        own.seeking(12_000)
        assertTrue("before the target too", own.isOwnSeek(11_960))
    }

    @Test
    fun thePhrasesAreLoggedOncePerChange() {
        val none = PhrasesSeen("ep1", 0, "none")
        val first = PhrasesSeen("ep1", 12, "the store")
        val more = PhrasesSeen("ep1", 30, "the player screen")
        val other = PhrasesSeen("ep2", 8, "the store")

        assertEquals("Episode ep1: no transcript yet: no pauses", none.changeLine(null))
        assertNull("unchanged", none.changeLine(none))
        assertEquals("Episode ep1: 12 phrases from the store", first.changeLine(null))
        assertEquals(
            "transcription brought the first",
            "Episode ep1: now 12 phrases from the store",
            first.changeLine(none),
        )
        assertEquals("Episode ep1: now 30 phrases from the player screen", more.changeLine(first))
        assertEquals("another episode starts over", "Episode ep2: 8 phrases from the store", other.changeLine(more))
        assertNull(more.changeLine(more))
    }
}
