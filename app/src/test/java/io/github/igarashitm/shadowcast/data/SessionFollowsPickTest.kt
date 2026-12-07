package io.github.igarashitm.shadowcast.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionFollowsPickTest {
    private val hour = 3_600_000L
    private val a =
        Episode(id = "a", uri = null, title = "a", durationMs = hour, positionMs = 42_000, lastOpenedAt = 1_000)
    private val b = Episode(
        id = "b",
        uri = null,
        title = "b",
        durationMs = hour,
        positionMs = 1_111_000,
        lastOpenedAt = 5_000,
    )

    private fun pick(playing: Boolean = false, last: Episode = b) =
        MiniPlayerPick.of(a, ended = false, 42_000, playing, last, emptyList(), activeAt = 2_000) { true }

    @Test
    fun withAPausedEpisodeAndAnOfferPlayLoadsTheOffer() {
        val follow = SessionFollowsPick.of(pick(), "a", isPlaying = false, playerOnScreen = false)
        assertEquals("b", follow?.episode?.id)
        assertEquals(1_111_000L, follow?.positionMs)
    }

    @Test
    fun withoutAnOfferPlayResumesTheLoadedEpisode() {
        assertNull(SessionFollowsPick.of(pick(last = a), "a", isPlaying = false, playerOnScreen = false))
    }

    @Test
    fun whilePlayingNothingChanges() {
        assertNull(SessionFollowsPick.of(pick(playing = true), "a", isPlaying = true, playerOnScreen = false))
        assertNull(
            "even with an offer computed a moment before",
            SessionFollowsPick.of(pick(), "a", isPlaying = true, playerOnScreen = false),
        )
    }

    @Test
    fun theFullPlayerOnScreenKeepsTheLoadedEpisode() {
        assertNull(SessionFollowsPick.of(pick(), "a", isPlaying = false, playerOnScreen = true))
    }

    @Test
    fun withNothingLoadedResumptionDecides() {
        assertNull(SessionFollowsPick.of(pick(), null, isPlaying = false, playerOnScreen = false))
    }

    @Test
    fun anOfferOfTheLoadedEpisodeItselfChangesNothing() {
        val same = MiniPlayerPick(a, positionMs = 0, isPlaying = false, loaded = false)
        assertNull(SessionFollowsPick.of(same, "a", isPlaying = false, playerOnScreen = false))
    }
}
