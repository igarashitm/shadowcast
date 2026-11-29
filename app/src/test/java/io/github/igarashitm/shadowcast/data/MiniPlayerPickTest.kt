package io.github.igarashitm.shadowcast.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniPlayerPickTest {
    private val hour = 3_600_000L

    private fun episode(id: String, positionMs: Long = 0, playedAt: Long? = null) =
        Episode(id = id, uri = null, title = id, durationMs = hour, positionMs = positionMs, playedAt = playedAt)

    private fun pick(
        loaded: Episode? = null,
        ended: Boolean = false,
        last: Episode? = null,
        upNext: List<Episode> = emptyList(),
        unplayable: Set<String> = emptySet(),
    ) = MiniPlayerPick.of(loaded, ended, positionMs = 99_000, isPlaying = true, last, upNext) { it.id !in unplayable }

    @Test
    fun theLoadedEpisodeIsShownAsItPlays() {
        val pick = requireNotNull(pick(loaded = episode("now"), last = episode("other", 5_000)))
        assertEquals("now", pick.episode.id)
        assertEquals(99_000L, pick.positionMs)
        assertTrue(pick.isPlaying)
        assertTrue(pick.loaded)
    }

    @Test
    fun beforeAnythingIsLoadedTheResumePickIsOfferedPaused() {
        val pick = requireNotNull(pick(last = episode("last", 1_234_000), upNext = listOf(episode("q1"))))
        assertEquals("last", pick.episode.id)
        assertEquals(1_234_000L, pick.positionMs)
        assertFalse(pick.isPlaying)
        assertFalse(pick.loaded)
    }

    @Test
    fun afterTheLoadedEpisodeEndsTheNextPlayableUpNextEpisodeIsOffered() {
        val finished = episode("done", hour - 5_000, playedAt = 1L)
        val pick = pick(
            loaded = finished,
            ended = true,
            last = finished,
            upNext = listOf(episode("gone"), episode("q2", 7_000)),
            unplayable = setOf("gone"),
        )
        assertEquals("q2", requireNotNull(pick).episode.id)
        assertEquals(7_000L, pick.positionMs)
        assertFalse(pick.loaded)
    }

    @Test
    fun withNothingPlayableThereIsNoBar() {
        assertNull(pick())
        assertNull(pick(last = episode("removed"), unplayable = setOf("removed")))
        val finished = episode("done", hour, playedAt = 1L)
        assertNull(pick(loaded = finished, ended = true, last = finished))
    }
}
