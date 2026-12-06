package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The player's status line and its sync note: what each transcription and sync state tells the user. */
@RunWith(AndroidJUnit4::class)
class StatusLineTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private fun show(state: PlayerState) {
        compose.setContent {
            MaterialTheme {
                StatusLine(state, onRequestPermission = { calls += "permission" }, onRetry = {
                    calls +=
                        "retry"
                })
            }
        }
    }

    @Test
    fun transcribingShowsHowFarItHasCome() {
        show(
            PlayerState(
                status = TranscriptStatus.Transcribing(processedMs = 65_000, totalMs = 600_000, engine = "Parakeet"),
            ),
        )
        compose.onNodeWithText("1:05 / 10:00", substring = true).assertExists()
        compose.onNodeWithText("Parakeet", substring = true).assertExists()
    }

    @Test
    fun aFailureSaysWhatHappenedAndOffersARetry() {
        show(PlayerState(status = TranscriptStatus.Failed(UiText.Raw("No audio"))))
        compose.onNodeWithText("Transcription failed: No audio").assertExists()
        compose.onNodeWithText("Retry").performClick()
        assertEquals(listOf("retry"), calls)
    }

    @Test
    fun aPermissionRequestAsksBeforeTranscribing() {
        show(PlayerState(status = TranscriptStatus.NeedsPermission))
        compose.onNodeWithText("microphone", substring = true).assertExists()
        compose.onNodeWithText("Allow", substring = true).performClick()
        assertEquals(listOf("permission"), calls)
    }

    @Test
    fun aSyncedTranscriptCountsTheMarkedAds() {
        show(PlayerState(status = TranscriptStatus.Done, sync = SyncState.Synced(ads = 2)))
        compose.onNodeWithText("Synced with the audio; 2 inserted ads marked").assertExists()
    }

    @Test
    fun syncWithoutPermissionAsksForIt() {
        show(PlayerState(status = TranscriptStatus.Done, sync = SyncState.NeedsPermission))
        compose.onNodeWithText("To sync this transcript", substring = true).assertExists()
        compose.onNodeWithText("Allow").performClick()
        assertEquals(listOf("permission"), calls)
    }

    @Test
    fun withoutARecognizerTheNoteSaysWhereTheTimingsComeFrom() {
        show(PlayerState(status = TranscriptStatus.Done, sync = SyncState.TextOnly))
        compose.onNodeWithText("Text only: this device can't time it to the audio.").assertExists()
    }

    @Test
    fun publisherTimingsWarnThatAdsMayShiftThem() {
        show(PlayerState(status = TranscriptStatus.Done, sync = SyncState.PublisherTimings))
        compose.onNodeWithText("Timings from the publisher; inserted ads may shift them.").assertExists()
    }

    @Test
    fun loadingThePublishersTranscriptSaysSo() {
        show(PlayerState(status = TranscriptStatus.LoadingPublisherTranscript))
        compose.onNodeWithText("Loading the publisher's transcript…").assertExists()
    }
}
