package io.github.igarashitm.shadowcast.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncTriggersTest {
    @Test
    fun aPauseOrAnEndSyncsAFewSecondsLater() {
        assertEquals(SyncRequest("paused", 5_000), SyncTriggers.of(PlaybackChange.Paused))
        assertEquals(SyncRequest("episode finished", 5_000), SyncTriggers.of(PlaybackChange.Ended))
    }

    @Test
    fun startingPlaybackDoesNotSync() {
        assertNull(SyncTriggers.of(PlaybackChange.Started))
    }

    @Test
    fun onlyARequestWithoutDelayIsImmediate() {
        assertTrue(SyncRequest("app in the foreground", 0).immediate)
        assertFalse(SyncRequest("paused", 5_000).immediate)
    }
}
