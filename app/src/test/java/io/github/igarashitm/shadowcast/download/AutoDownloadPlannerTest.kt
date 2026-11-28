package io.github.igarashitm.shadowcast.download

import io.github.igarashitm.shadowcast.data.db.DownloadState
import io.github.igarashitm.shadowcast.data.db.EpisodeEntity
import io.github.igarashitm.shadowcast.download.AutoDownloadPlanner.PodcastRule
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoDownloadPlannerTest {
    private val day = 86_400_000L
    private val mb = 1024L * 1024

    private fun ep(
        id: String,
        published: Long,
        podcast: Long = 1,
        played: Long? = null,
        local: String? = null,
        download: DownloadState? = null,
        bytes: Long? = 50 * mb,
        audio: String? = "https://x/$id.mp3",
    ) = EpisodeEntity(
        id = id,
        podcastId = podcast,
        title = id,
        publishedAt = published,
        audioUrl = audio,
        audioBytes = bytes,
        localUri = local,
        playedAt = played,
        download = download,
        addedAt = 0,
    )

    private fun plan(
        episodes: List<EpisodeEntity>,
        rules: List<PodcastRule> = listOf(PodcastRule(1, autoDownload = true, keepLatest = 2)),
        limit: Long? = null,
        deleteAfter: Long? = null,
        now: Long = 100 * day,
    ) = AutoDownloadPlanner.plan(rules, episodes, { it.audioBytes ?: 0 }, limit, deleteAfter, now)

    @Test
    fun downloadsNewestUnplayedUpToKeepLatest() {
        val result = plan(listOf(ep("old", 1), ep("mid", 2), ep("new", 3)))

        assertEquals(listOf("new", "mid"), result.download)
    }

    @Test
    fun neverReachesIntoTheBackCatalog() {
        val result =
            plan(listOf(ep("old", 1), ep("mid", 2, local = "file:///mid"), ep("new", 3, local = "file:///new")))

        assertEquals(emptyList<String>(), result.download)
    }

    @Test
    fun skipsPlayedFailedAndQueuedEpisodes() {
        val result = plan(
            listOf(
                ep("a", 5, played = 1),
                ep("b", 4, download = DownloadState.Failed),
                ep("c", 3, download = DownloadState.Queued),
                ep("d", 2),
                ep("e", 1, audio = null),
            ),
            rules = listOf(PodcastRule(1, autoDownload = true, keepLatest = 3)),
        )

        assertEquals(listOf("d"), result.download)
    }

    @Test
    fun respectsPerPodcastSwitch() {
        val result = plan(
            listOf(ep("a1", 2, podcast = 1), ep("b1", 3, podcast = 2)),
            rules = listOf(
                PodcastRule(1, autoDownload = false, keepLatest = 3),
                PodcastRule(2, autoDownload = true, keepLatest = 1),
            ),
        )

        assertEquals(listOf("b1"), result.download)
    }

    @Test
    fun staysWithinStorageLimit() {
        val result = plan(
            listOf(
                ep("have", 1, local = "file:///have", bytes = 60 * mb),
                ep("big", 3, bytes = 50 * mb),
                ep(
                    "small",
                    2,
                    bytes =
                        20 * mb,
                ),
            ),
            rules = listOf(PodcastRule(1, autoDownload = true, keepLatest = 3)),
            limit = 100 * mb,
        )

        assertEquals(listOf("small"), result.download)
        assertEquals(1, result.skippedForSpace)
    }

    @Test
    fun deletesPlayedDownloadsAfterGracePeriod() {
        val now = 100 * day
        val result = plan(
            listOf(
                ep("long-ago", 1, played = now - 3 * day, local = "file:///a"),
                ep("just-now", 2, played = now - day / 2, local = "file:///b"),
                ep("not-downloaded", 3, played = now - 9 * day),
            ),
            deleteAfter = day,
            now = now,
        )

        assertEquals(listOf("long-ago"), result.delete)
    }

    @Test
    fun freedSpaceCountsTowardsLimit() {
        val now = 100 * day
        val result = plan(
            listOf(
                ep("played", 1, played = now - 2 * day, local = "file:///p", bytes = 80 * mb),
                ep(
                    "new",
                    2,
                    bytes =
                        50 * mb,
                ),
            ),
            limit = 100 * mb,
            deleteAfter = day,
            now = now,
        )

        assertEquals(listOf("played"), result.delete)
        assertEquals(listOf("new"), result.download)
    }

    @Test
    fun keepsPlayedDownloadsWhenDeletionIsOff() {
        assertEquals(emptyList<String>(), plan(listOf(ep("p", 1, played = 1, local = "file:///p"))).delete)
    }

    @Test
    fun episodesOfARemovedPodcastAreNeverDownloaded() {
        val leftOver = listOf(ep("orphan1", 5, podcast = 9), ep("orphan2", 6, podcast = 9))
        val result = plan(leftOver + ep("kept", 4))

        assertEquals(listOf("kept"), result.download)
    }
}
