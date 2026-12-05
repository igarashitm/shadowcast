package io.github.igarashitm.shadowcast.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayedRulesTest {
    private val hour = 3_600_000L

    @Test
    fun nearEndWhenLittleRemains() {
        assertTrue(PlayedRules.isNearEnd(hour - 29_000, hour))
        assertFalse(PlayedRules.isNearEnd(hour - 31 * 60_000, hour))
    }

    @Test
    fun nearEndAfterMostOfEpisode() {
        assertTrue(PlayedRules.isNearEnd((hour * 0.95).toLong(), hour))
        assertFalse(PlayedRules.isNearEnd((hour * 0.9).toLong(), hour))
    }

    @Test
    fun shortEpisodesUseRemainingTime() {
        assertTrue(PlayedRules.isNearEnd(1_000, 20_000))
    }

    @Test
    fun unknownDurationIsNeverNearEnd() {
        assertFalse(PlayedRules.isNearEnd(10_000, 0))
        assertFalse(PlayedRules.isNearEnd(0, hour))
    }

    @Test
    fun playedEpisodesLeftAtTheEndStartOver() {
        assertEquals(0L, PlayedRules.startPosition(hour - 5_000, hour, played = true))
        assertEquals(600_000L, PlayedRules.startPosition(600_000, hour, played = true))
        assertEquals(hour - 5_000, PlayedRules.startPosition(hour - 5_000, hour, played = false))
    }

    @Test
    fun anEpisodeInThePlayerOpensWhereThePlayerIs() {
        val short = 69_000L
        assertEquals(
            "paused near the end, then back a phrase",
            35_000L,
            PlayedRules.openPosition(42_000, playerMs = 35_000, short, played = true),
        )
        assertEquals("not in the player", 0L, PlayedRules.openPosition(42_000, playerMs = null, short, played = true))
        assertEquals(
            "not in the player, not played",
            42_000L,
            PlayedRules.openPosition(42_000, playerMs = null, short, played = false),
        )
    }

    @Test
    fun derivesProgress() {
        val base = Episode(id = "a", uri = null, title = "A", durationMs = hour)
        assertEquals(EpisodeProgress.New, base.progress)
        assertEquals(EpisodeProgress.InProgress, base.copy(positionMs = 5).progress)
        assertEquals(EpisodeProgress.Played, base.copy(positionMs = 5, playedAt = 1).progress)
    }
}
