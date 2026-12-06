package io.github.igarashitm.shadowcast.ui

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.MiniPlayerPick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The mini player (68921bd): it shows the loaded episode, or the one play would resume, paused at
 * its position, and its button plays without opening the player.
 */
@RunWith(AndroidJUnit4::class)
class MiniPlayerTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val episode = Episode("e", Uri.parse("file:///e.mp3"), "Small talk at work", durationMs = 600_000)

    private fun show(pick: MiniPlayerPick) {
        compose.setContent {
            MaterialTheme { MiniPlayer(pick, onExpand = { calls += "expand" }, onTogglePlay = { calls += "play" }) }
        }
    }

    @Test
    fun theResumePickShowsWherePlayWouldStartAndPlaysWithoutOpening() {
        show(MiniPlayerPick(episode, positionMs = 125_000, isPlaying = false, loaded = false))
        compose.onNodeWithText("Small talk at work").assertExists()
        compose.onNodeWithText("2:05 / 10:00").assertExists()
        compose.onNodeWithContentDescription("Play").performClick()
        assertEquals(listOf("play"), calls)
    }

    @Test
    fun aPlayingEpisodeOffersPauseAndTheBarOpensThePlayer() {
        show(MiniPlayerPick(episode, positionMs = 0, isPlaying = true, loaded = true))
        compose.onNodeWithContentDescription("Pause").performClick()
        compose.onNodeWithText("Small talk at work").performClick()
        assertEquals(listOf("play", "expand"), calls)
    }

    @Test
    fun anUnknownLengthShowsOnlyThePosition() {
        show(MiniPlayerPick(episode.copy(durationMs = 0), positionMs = 65_000, isPlaying = false, loaded = false))
        compose.onNodeWithText("1:05").assertExists()
    }
}
