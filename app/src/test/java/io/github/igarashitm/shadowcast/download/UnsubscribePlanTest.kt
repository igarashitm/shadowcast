package io.github.igarashitm.shadowcast.download

import io.github.igarashitm.shadowcast.data.db.DownloadState
import io.github.igarashitm.shadowcast.data.db.EpisodeEntity
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class UnsubscribePlanTest {
    private fun ep(id: String, local: String? = null, download: DownloadState? = null, bytes: Long = 0) = EpisodeEntity(
        id = id,
        podcastId = 1,
        title = id,
        localUri = local,
        download = download,
        downloadedBytes = bytes,
        addedAt = 0,
    )

    private fun part(e: EpisodeEntity) = File("/media/show/${e.id}.mp3.part")

    @Test
    fun onlyEpisodesWithADownloadAreCleanedUp() {
        val episodes = (1..500).map { ep("old$it") } + listOf(
            ep("done", local = "file:///media/show/done.mp3"),
            ep("running", download = DownloadState.Downloading, bytes = 4_000),
            ep("queued", download = DownloadState.Queued),
            ep("stopped", bytes = 1_000),
            ep("opened", local = "content://com.android.providers/document/9"),
        )
        val plan = UnsubscribePlan.of(episodes, ::part)

        assertEquals(listOf("running", "queued"), plan.cancel)
        assertEquals(
            listOf(
                File("/media/show/done.mp3"),
                File("/media/show/running.mp3.part"),
                File("/media/show/queued.mp3.part"),
                File("/media/show/stopped.mp3.part"),
            ),
            plan.files,
        )
    }

    @Test
    fun nothingToCleanUpForAPodcastNeverDownloaded() {
        assertEquals(UnsubscribePlan(emptyList(), emptyList()), UnsubscribePlan.of((1..50).map { ep("e$it") }, ::part))
    }
}
