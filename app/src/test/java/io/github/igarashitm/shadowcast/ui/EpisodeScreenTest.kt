package io.github.igarashitm.shadowcast.ui

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.db.DownloadState
import io.github.igarashitm.shadowcast.feed.Chapter
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * An episode's page: the main button follows where the episode is (resume, play, cancel the
 * download or download it), Up Next toggles, and chapters jump only once the audio is on the device.
 */
@RunWith(AndroidJUnit4::class)
class EpisodeScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val remote =
        Episode("e", null, "Idioms at work", durationMs = 600_000, audioUrl = "https://example.com/e.mp3")
    private val downloaded = remote.copy(uri = Uri.parse("file:///e.mp3"))
    private val chapters = ChaptersState.Loaded(listOf(Chapter(0, "Intro", null), Chapter(95_000, null, null)))

    private fun show(episode: Episode, chapters: ChaptersState? = null) {
        compose.setContent {
            MaterialTheme {
                EpisodeScreen(
                    episode = episode,
                    podcastTitle = "Small Talk",
                    chapters = chapters,
                    onBack = { calls += "back" },
                    onPlay = { calls += "play" },
                    onPlayFrom = { calls += "from $it" },
                    onDownload = { calls += "download" },
                    onCancelDownload = { calls += "cancel" },
                    onSetQueued = { calls += "queued $it" },
                )
            }
        }
    }

    @Test
    fun anEpisodeNotOnTheDeviceOffersDownloadAndUpNext() {
        show(remote)
        compose.onNodeWithText("Download").performClick()
        compose.onNodeWithText("Add to Up Next").performClick()
        assertEquals(listOf("download", "queued true"), calls)
    }

    @Test
    fun aDownloadUnderwayCanBeCancelled() {
        show(remote.copy(download = DownloadState.Downloading, queuePosition = 1))
        compose.onNodeWithText("Cancel download").performClick()
        compose.onNodeWithText("Remove from Up Next").performClick()
        assertEquals(listOf("cancel", "queued false"), calls)
    }

    @Test
    fun aDownloadedEpisodePlaysOrResumes() {
        show(downloaded.copy(positionMs = 60_000))
        compose.onNodeWithText("Resume").performClick()
        assertEquals(listOf("play"), calls)
    }

    @Test
    fun chaptersJumpOnceTheAudioIsOnTheDevice() {
        show(downloaded, chapters)
        compose.onNodeWithText("Untitled chapter").performClick()
        assertEquals(listOf("from 95000"), calls)
        compose.onNodeWithText("Download the episode to play from a chapter.").assertDoesNotExist()
    }

    @Test
    fun withoutTheAudioChaptersSayToDownloadFirst() {
        show(remote, chapters)
        compose.onNodeWithText("Download the episode to play from a chapter.").assertExists()
        compose.onNodeWithText("Intro").performClick()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun loadingChaptersSaysSo() {
        show(downloaded, ChaptersState.Loading)
        compose.onNodeWithText("Loading chapters…").assertExists()
    }
}
