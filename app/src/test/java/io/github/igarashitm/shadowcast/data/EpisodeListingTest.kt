package io.github.igarashitm.shadowcast.data

import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeListingTest {
    private fun episode(id: String, publishedAt: Long?, positionMs: Long = 0, playedAt: Long? = null) = Episode(
        id = id,
        uri = null,
        durationMs = 3_600_000,
        title = id,
        publishedAt = publishedAt,
        positionMs = positionMs,
        playedAt = playedAt,
    )

    private val new = episode("new", 300)
    private val half = episode("half", 200, positionMs = 60_000)
    private val played = episode("played", 100, playedAt = 1L)
    private val undated = episode("undated", null)
    private val sameDayLater = episode("sameDayLater", 200)
    private val all = listOf(undated, played, half, new)

    private fun ids(filter: EpisodeFilter, sort: EpisodeSort = EpisodeSort.NewestFirst, episodes: List<Episode> = all) =
        EpisodeListing.of(episodes, filter, sort).map { it.id }

    @Test
    fun newestFirstWithUndatedEpisodesLast() {
        assertEquals(listOf("new", "half", "played", "undated"), ids(EpisodeFilter.All))
    }

    @Test
    fun oldestFirstWithUndatedEpisodesStillLast() {
        assertEquals(listOf("played", "half", "new", "undated"), ids(EpisodeFilter.All, EpisodeSort.OldestFirst))
    }

    @Test
    fun episodesOfTheSameDateReverseWithTheOrder() {
        val sameDay = listOf(sameDayLater, half)
        assertEquals(listOf("sameDayLater", "half"), ids(EpisodeFilter.All, episodes = sameDay))
        assertEquals(listOf("half", "sameDayLater"), ids(EpisodeFilter.All, EpisodeSort.OldestFirst, sameDay))
    }

    @Test
    fun unplayedIncludesHalfListenedEpisodes() {
        assertEquals(listOf("new", "half", "undated"), ids(EpisodeFilter.Unplayed))
    }

    @Test
    fun playedIsOnlyFinishedEpisodes() {
        assertEquals(listOf("played"), ids(EpisodeFilter.Played))
        assertEquals(emptyList<String>(), ids(EpisodeFilter.Played, episodes = listOf(new, half)))
    }
}
