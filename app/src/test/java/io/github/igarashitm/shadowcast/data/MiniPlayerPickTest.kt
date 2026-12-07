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

    private fun opened(id: String, at: Long, positionMs: Long = 0, playedAt: Long? = null) =
        episode(id, positionMs, playedAt).copy(lastOpenedAt = at)

    /** The tablet has A loaded and paused; the phone opened B; what does the bar show? */
    private fun handOff(
        a: Episode = opened("a", at = 1_000),
        b: Episode = opened("b", at = 5_000, positionMs = 1_111_000),
        playing: Boolean = false,
        playedHereAt: Long = 2_000,
    ) = requireNotNull(
        MiniPlayerPick.of(a, ended = false, 42_000, playing, last = b, upNext = emptyList(), activeAt = playedHereAt) {
            true
        },
    )

    @Test
    fun whilePausedANewerOpenElsewhereIsOfferedAtItsSyncedPosition() {
        val pick = handOff()
        assertEquals("b", pick.episode.id)
        assertEquals(1_111_000L, pick.positionMs)
        assertFalse(pick.isPlaying)
        assertFalse("nothing is loaded until the user plays or opens it", pick.loaded)
    }

    @Test
    fun whilePlayingTheBarNeverSwitches() {
        val pick = handOff(playing = true)
        assertEquals("a", pick.episode.id)
        assertTrue(pick.loaded)
    }

    @Test
    fun anOpenElsewhereBeforeTheLastPlayHereKeepsTheLoadedEpisode() {
        assertEquals("a", handOff(playedHereAt = 6_000).episode.id)
    }

    @Test
    fun anOpenHereAfterTheOneElsewhereKeepsTheLoadedEpisode() {
        assertEquals("a", handOff(a = opened("a", at = 6_000), playedHereAt = 0).episode.id)
    }

    @Test
    fun theLoadedEpisodeIsKeptWhenItIsTheLastOpened() {
        val a = opened("a", at = 1_000)
        assertEquals("a", handOff(a = a, b = a.copy(lastOpenedAt = 9_000)).episode.id)
    }

    @Test
    fun onceFinishedElsewhereOnlyItsOpenHereCounts() {
        val playedElsewhere = opened("a", at = 1_000, positionMs = 600_000, playedAt = 4_000)
        assertEquals(
            "a later play here doesn't hold it",
            "b",
            handOff(a = playedElsewhere, playedHereAt = 6_000).episode.id,
        )
        assertEquals(
            "unless it was opened here after",
            "a",
            handOff(a = playedElsewhere.copy(lastOpenedAt = 6_000)).episode.id,
        )
    }

    @Test
    fun aFinishedEpisodeOpenedElsewhereIsNotOffered() {
        val finished = opened("b", at = 5_000, positionMs = hour, playedAt = 5_000)
        assertEquals("a", handOff(b = finished).episode.id)
    }
}
