package io.github.igarashitm.shadowcast.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionFollowsPositionTest {
    private val synced = SyncedPosition("b", 600_000)

    @Test
    fun thePausedSessionMovesToTheSyncedPosition() {
        assertEquals(600_000L, SessionFollowsPosition.of(synced, "b", isPlaying = false, positionMs = 100_000))
    }

    @Test
    fun playingAudioNeverJumps() {
        assertNull(SessionFollowsPosition.of(synced, "b", isPlaying = true, positionMs = 100_000))
    }

    @Test
    fun anotherEpisodeInTheSessionStaysWhereItIs() {
        assertNull(SessionFollowsPosition.of(synced, "a", isPlaying = false, positionMs = 100_000))
        assertNull(SessionFollowsPosition.of(synced, null, isPlaying = false, positionMs = 0))
    }

    @Test
    fun alreadyThereChangesNothing() {
        assertNull(SessionFollowsPosition.of(synced, "b", isPlaying = false, positionMs = 600_000))
        assertNull(SessionFollowsPosition.of(null, "b", isPlaying = false, positionMs = 100_000))
    }
}
