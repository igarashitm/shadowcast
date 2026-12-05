package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.EpisodeActions.Download
import io.github.igarashitm.shadowcast.data.EpisodeActions.Tap
import io.github.igarashitm.shadowcast.data.db.DownloadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeActionsTest {
    private val episode =
        Episode(id = "e", uri = null, title = "E", durationMs = 60_000, audioUrl = "https://example.com/e.mp3")

    @Test
    fun aDownloadedEpisodeOpensAndCanBeDeleted() {
        val actions = EpisodeActions.of(episode, downloaded = true)
        assertEquals(Tap.Open, actions.tap)
        assertEquals(Download.Delete, actions.download)
    }

    @Test
    fun anEpisodeNotDownloadedDownloadsOnTapUnlessItIsAlreadyDownloading() {
        assertEquals(Tap.Download, EpisodeActions.of(episode).tap)
        assertEquals(Download.Start, EpisodeActions.of(episode).download)
        for (state in listOf(DownloadState.Queued, DownloadState.Downloading)) {
            val actions = EpisodeActions.of(episode.copy(download = state))
            assertEquals(state.name, Tap.Nothing, actions.tap)
            assertEquals(state.name, Download.Cancel, actions.download)
        }
        val failed = EpisodeActions.of(episode.copy(download = DownloadState.Failed))
        assertEquals("a failed download is tried again", Tap.Download, failed.tap)
        assertEquals(Download.Start, failed.download)
    }

    @Test
    fun anEpisodeWithoutAudioCanOnlyBeShownAndMarked() {
        val actions = EpisodeActions.of(episode.copy(audioUrl = null))
        assertEquals(Tap.Nothing, actions.tap)
        assertNull(actions.download)
        assertFalse(actions.queueable)
        assertFalse(actions.playNext)
    }

    @Test
    fun aPlayedEpisodeIsNotOfferedForUpNextUnlessItIsOnIt() {
        val played = episode.copy(playedAt = 1)
        assertFalse(EpisodeActions.of(played).queueable)
        assertFalse(EpisodeActions.of(played).playNext)
        val queued = EpisodeActions.of(played.copy(queuePosition = 1))
        assertTrue("it can still be taken off", queued.queueable)
        assertTrue(queued.queued)
        assertTrue(EpisodeActions.of(episode).queueable)
        assertFalse(EpisodeActions.of(episode).queued)
        assertTrue(EpisodeActions.of(episode).playNext)
    }
}
