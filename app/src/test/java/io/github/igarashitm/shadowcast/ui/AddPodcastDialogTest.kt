package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.feed.SearchPage
import io.github.igarashitm.shadowcast.feed.SearchResult
import io.github.igarashitm.shadowcast.feed.ShowFilters
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Add podcast dialog on the JVM: subscribing to an address, searching, and the results. */
@RunWith(AndroidJUnit4::class)
class AddPodcastDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val idioms =
        SearchResult("Idiom Hour", "Linda", "https://example.com/idioms.xml", null, 12, genres = listOf("Education"))
    private val news =
        SearchResult("Slow News", "Sam", "https://example.com/news.xml", null, 40, genres = listOf("News"))

    private fun page(
        query: String = "",
        results: List<SearchResult> = emptyList(),
        filters: ShowFilters = ShowFilters(),
    ) = SearchPage(query, results, emptyMap(), filters, studyLanguage = "en", nowMs = 0)

    private fun show(state: AddPodcastState, subscribed: Set<String> = emptySet()) {
        compose.setContent {
            MaterialTheme {
                AddPodcastDialog(
                    state = state,
                    subscribedFeeds = subscribed,
                    onSubscribe = { calls += "subscribe $it" },
                    onInput = {},
                    onSearch = { calls += "search $it" },
                    onSearchFilters = { calls += "filters ${it.category}" },
                    onImportOpml = { calls += "import" },
                    onDismiss = {},
                    preview = PreviewActions(
                        onOpen = { calls += "preview ${it.title}" },
                        onBack = {},
                        onSubscribe = {},
                        onOpenSubscribed = {},
                    ),
                )
            }
        }
    }

    private fun type(text: String) =
        compose.onNodeWithText("Search by name, or paste a feed address").performTextInput(text)

    @Test
    fun aFeedAddressIsSubscribedToAndWordsAreSearched() {
        show(AddPodcastState(page()))
        type("https://example.com/feed.xml")
        compose.onNodeWithText("Subscribe").performClick()
        assertEquals(listOf("subscribe https://example.com/feed.xml"), calls)
    }

    @Test
    fun wordsAreSearched() {
        show(AddPodcastState(page()))
        type("idioms")
        compose.onNodeWithText("Search").performClick()
        assertEquals(listOf("search idioms"), calls)
    }

    @Test
    fun beforeSearchingItOffersAnOpmlImport() {
        show(AddPodcastState(page()))
        compose.onNodeWithText("Import OPML file from another app…").performClick()
        assertEquals(listOf("import"), calls)
    }

    @Test
    fun resultsSayWhichAreSubscribedAndOpenTheirPreview() {
        show(AddPodcastState(page("slow", listOf(idioms, news))), subscribed = setOf("https://example.com/news.xml"))
        compose.onNodeWithText("Subscribed", substring = true).assertExists()
        compose.onNodeWithText("Sam", substring = true).assertExists()
        compose.onNodeWithText("Idiom Hour").performClick()
        assertEquals(listOf("preview Idiom Hour"), calls)
    }

    @Test
    fun resultsHiddenByTheCategoryOfferToClearIt() {
        show(AddPodcastState(page("slow", listOf(idioms, news), ShowFilters(category = "Comedy"))))
        compose.onNodeWithText("Clear category").performClick()
        assertEquals(listOf("filters null"), calls)
    }

    @Test
    fun noResultsSuggestTheFeedAddress() {
        show(AddPodcastState(page("zzz")))
        compose.onNodeWithText("No podcasts found for “zzz”", substring = true).assertExists()
    }
}
