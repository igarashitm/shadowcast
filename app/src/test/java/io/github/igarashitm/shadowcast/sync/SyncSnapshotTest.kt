package io.github.igarashitm.shadowcast.sync

import io.github.igarashitm.shadowcast.data.EpisodeSort
import io.github.igarashitm.shadowcast.data.db.EpisodeEntity
import io.github.igarashitm.shadowcast.data.db.PodcastEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SyncSnapshotTest {
    private val feed = "https://example.com/feed.xml"
    private val podcast = PodcastEntity(
        id = 1,
        feedUrl = feed,
        title = "Shadow Practice",
        author = null,
        description = null,
        link = null,
        artworkUrl = null,
        etag = null,
        lastModified = null,
        subscribedAt = 100,
        lastRefreshedAt = null,
        autoDownload = false,
        keepLatest = 5,
        episodeSort = EpisodeSort.OldestFirst,
        languageOverride = "ja",
    )

    private fun episode(id: String, feedKey: String? = "guid-$id", podcastId: Long? = 1) = EpisodeEntity(
        id = id,
        podcastId = podcastId,
        feedKey = feedKey,
        title = id,
        addedAt = 1,
        positionMs = 3_000,
        playedAt = if (id == "played") 50L else null,
        lastOpenedAt = 40,
    )

    private val snapshot = SyncSnapshot.of(
        listOf(podcast),
        listOf(episode("a"), episode("played"), episode("no-key", feedKey = null), episode("file", podcastId = null)),
        queueIds = listOf("file", "played", "a"),
    )

    @Test
    fun podcastEpisodesAreKeyedByFeedAndItem() {
        assertEquals(
            mapOf(
                EpisodeKey(feed, "guid-a") to LocalEpisode(false, 3_000, null, 40),
                EpisodeKey(feed, "guid-played") to LocalEpisode(true, 3_000, 50, 40),
            ),
            snapshot.local.episodes,
        )
        assertEquals("a", snapshot.ids[EpisodeKey(feed, "guid-a")])
    }

    @Test
    fun podcastSettingsAreWhatSyncCarries() {
        assertEquals(
            mapOf(feed to LocalPodcast("OldestFirst", AutoDownload(false, 5), "ja", subscribedAt = 100)),
            snapshot.local.podcasts,
        )
    }

    @Test
    fun upNextKeepsOnlyEpisodesSyncKnowsInOrder() {
        assertEquals(listOf(EpisodeKey(feed, "guid-played"), EpisodeKey(feed, "guid-a")), snapshot.local.upNext)
    }

    @Test
    fun theLoadedEpisodeIsFoundByItsId() {
        assertEquals(EpisodeKey(feed, "guid-a"), snapshot.keyOf("a"))
        assertNull("a file isn't synced", snapshot.keyOf("file"))
        assertNull(snapshot.keyOf(null))
    }
}
