package io.github.igarashitm.shadowcast.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackResumptionTest {
    private val hour = 3_600_000L

    private fun episode(positionMs: Long, playedAt: Long? = null) = Episode(
        id = "e1",
        uri = null,
        title = "Episode",
        durationMs = hour,
        positionMs = positionMs,
        playedAt = playedAt,
    )

    private fun resume(episode: Episode?, playable: Boolean = true) = PlaybackResumption.of(episode) { playable }

    @Test
    fun theLastEpisodeResumesWhereItWasLeft() {
        val resume = requireNotNull(resume(episode(positionMs = 1_234_000)))
        assertEquals("e1", resume.episode.id)
        assertEquals(1_234_000L, resume.startMs)
        assertEquals("a new episode starts at the beginning", 0L, requireNotNull(resume(episode(0))).startMs)
    }

    @Test
    fun aPlayedEpisodeLeftPartWayResumesThere() {
        assertEquals(600_000L, requireNotNull(resume(episode(600_000, playedAt = 1L))).startMs)
    }

    @Test
    fun aFinishedEpisodeIsNotStartedOver() {
        assertNull(resume(episode(hour - 10_000, playedAt = 1L)))
        assertNull("marked played without listening", resume(episode(0, playedAt = 1L)))
    }

    @Test
    fun nothingOpenedOrNothingToPlayResumesNothing() {
        assertNull(resume(null))
        assertNull(resume(episode(1_000), playable = false))
    }
}
