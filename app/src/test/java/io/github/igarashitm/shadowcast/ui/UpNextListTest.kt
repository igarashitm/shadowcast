package io.github.igarashitm.shadowcast.ui

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.data.Episode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Up Next list on the JVM: what it shows of each episode and what it asks of its owner. */
@RunWith(AndroidJUnit4::class)
class UpNextListTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val actions = UpNextActions(
        open = { calls += "open ${it.id}" },
        remove = { calls += "remove ${it.id}" },
        move = { e, to -> calls += "move ${e.id} $to" },
        playNext = { calls += "next ${it.id}" },
        playLast = { calls += "last ${it.id}" },
    )

    private fun episode(id: String, downloaded: Boolean = true, positionMs: Long = 0) = Episode(
        id = id,
        uri = if (downloaded) Uri.parse("file:///$id.mp3") else null,
        title = "Episode $id",
        durationMs = 600_000,
        positionMs = positionMs,
    )

    private fun show(queue: List<Episode>, transcribingAhead: String? = null) {
        compose.setContent { MaterialTheme { UpNext(actions, queue, transcribingAhead) } }
    }

    @Test
    fun anEmptyQueueSaysHowEpisodesJoinIt() {
        show(emptyList())
        compose.onNodeWithText("Up Next is empty.", substring = true).assertExists()
    }

    @Test
    fun eachEpisodeSaysWhereItStandsAndOpensOnlyWhenDownloaded() {
        show(
            listOf(episode("a", positionMs = 300_000), episode("b", downloaded = false), episode("c")),
            transcribingAhead = "c",
        )
        compose.onNodeWithText("5:00 left", substring = true).assertExists()
        compose.onNodeWithText("Waiting for download", substring = true).assertExists()
        compose.onNodeWithText("Transcribing", substring = true).assertExists()
        compose.onNodeWithText("Episode b").performClick()
        compose.onNodeWithText("Episode a").performClick()
        assertEquals(listOf("open a"), calls)
    }

    @Test
    fun aSavedPublisherTranscriptIsNamedEvenWithoutALink() {
        show(listOf(episode("a").copy(publisherEngine = "Publisher (JSON)")))
        compose.onNodeWithText("Publisher transcript", substring = true).assertExists()
    }

    @Test
    fun theMenuMovesOrRemovesAnEpisode() {
        show(listOf(episode("a")))
        for (item in listOf("Play next", "Move to the end", "Remove from Up Next")) {
            compose.onNodeWithText("⋮").performClick()
            compose.onNodeWithText(item).performClick()
        }
        assertEquals(listOf("next a", "last a", "remove a"), calls)
    }

    @Test
    fun draggingAnEpisodeDownSavesItsNewPlace() {
        show(listOf(episode("a"), episode("b"), episode("c")))
        compose.onAllNodesWithContentDescription("Drag to reorder", useUnmergedTree = true)[0]
            .performTouchInput { swipeDown(startY = centerY, endY = centerY + 300f, durationMillis = 600) }
        compose.waitForIdle()
        assertEquals(listOf("move a 1"), calls)
    }
}
