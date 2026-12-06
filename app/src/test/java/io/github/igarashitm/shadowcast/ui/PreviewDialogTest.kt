package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.feed.PodcastPreview
import io.github.igarashitm.shadowcast.feed.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A search result's preview before subscribing: the show from its feed with its latest episodes,
 * Subscribe (held while subscribing), Open for a show already followed, and why a feed didn't load.
 */
@RunWith(AndroidJUnit4::class)
class PreviewDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val actions = PreviewActions(
        onOpen = {},
        onBack = { calls += "back" },
        onSubscribe = { calls += "subscribe $it" },
        onOpenSubscribed = { calls += "open $it" },
    )
    private val result = SearchResult("Small Talk", "Mina", "https://example.com/feed", null, 120)
    private val preview = PodcastPreview(
        title = "Small Talk Daily",
        author = "Mina and Sam",
        description = null,
        artworkUrl = null,
        hasTranscripts = true,
        episodeCount = 120,
        latest = listOf(PodcastPreview.Episode("Idioms at work", null, 600_000)),
    )

    private fun show(state: PreviewState, subscribing: Boolean = false, message: UiText? = null) {
        compose.setContent { MaterialTheme { PreviewDialog(state, subscribing, message, actions) } }
    }

    @Test
    fun theFeedsOwnDetailsAndLatestEpisodesShowBeforeSubscribing() {
        show(PreviewState(result, preview))
        compose.onNodeWithText("Small Talk Daily").assertExists()
        compose.onNodeWithText("Has transcripts").assertExists()
        compose.onNodeWithText("Idioms at work").assertExists()
        compose.onNodeWithText("Subscribe").performClick()
        compose.onNodeWithText("‹ Results").performClick()
        assertEquals(listOf("subscribe https://example.com/feed", "back"), calls)
    }

    @Test
    fun subscribingCantBeAskedTwice() {
        show(PreviewState(result, preview), subscribing = true)
        compose.onNodeWithText("Subscribe").assertIsNotEnabled()
    }

    @Test
    fun aShowAlreadyFollowedOpensInsteadOfSubscribing() {
        show(PreviewState(result, preview, subscribedId = 7))
        compose.onNodeWithText("Subscribe").assertDoesNotExist()
        compose.onNodeWithText("Subscribed", substring = true).assertExists()
        compose.onNodeWithText("Open").performClick()
        assertEquals(listOf("open 7"), calls)
    }

    @Test
    fun aFeedThatDidntLoadSaysWhy() {
        show(PreviewState(result, error = UiText.Raw("The feed couldn't be read.")))
        compose.onNodeWithText("Small Talk").assertExists()
        compose.onNodeWithText("The feed couldn't be read.").assertExists()
    }
}
