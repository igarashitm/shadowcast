package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.db.PodcastEntity
import io.github.igarashitm.shadowcast.data.db.PodcastWithCount
import io.github.igarashitm.shadowcast.feed.ShowFilters
import io.github.igarashitm.shadowcast.settings.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryPageTest {
    private var nextId = 1L

    private fun podcast(title: String, language: String?, categories: String?, transcripts: Boolean = false) =
        PodcastWithCount(
            PodcastEntity(
                id = nextId++,
                feedUrl = "https://example.com/$title",
                title = title,
                author = null,
                description = null,
                link = null,
                artworkUrl = null,
                etag = null,
                lastModified = null,
                subscribedAt = 0,
                lastRefreshedAt = null,
                categories = categories,
                language = language,
            ),
            episodeCount = 10,
            unplayedCount = 2,
            hasTranscripts = transcripts,
        )

    private val english = podcast("English Talk", "en-us", "Education, Language Learning", transcripts = true)
    private val japanese = podcast("Nihongo", "ja", "Education")
    private val old = podcast("Old Subscription", null, null)
    private val tech = podcast("Tech", "EN", "Technology")
    private val page = LibraryPage(listOf(english, japanese, old, tech), ShowFilters(), "en")

    @Test
    fun languageFromTheFeedKeepsUnknownSubscriptions() {
        assertEquals(listOf(english, old, tech), page.copy(requested = ShowFilters(language = "en")).shown)
        assertEquals(listOf(japanese, old), page.copy(requested = ShowFilters(language = "ja")).shown)
        assertEquals(listOf("en", "ja"), page.languageChoices)
    }

    @Test
    fun categoryAndTranscriptsCombine() {
        assertEquals(listOf("Education", "Education", null, "Technology"), page.primaries)
        assertEquals(listOf(english, japanese), page.copy(requested = ShowFilters(category = "Education")).shown)
        assertEquals(
            "a subcategory isn't a chip of its own",
            ShowFilters(category = null),
            page.copy(requested = ShowFilters(category = "Language Learning")).filters,
        )
        assertEquals(listOf(english), page.copy(requested = ShowFilters(hasTranscripts = true)).shown)
        assertTrue(page.anyTranscripts)
        assertFalse(page.copy(podcasts = listOf(japanese)).anyTranscripts)
    }

    @Test
    fun aCategoryNoSubscriptionHasAnyMoreFallsBackToAll() {
        val chosen = page.copy(requested = ShowFilters(category = "Technology"))
        assertEquals(listOf(tech), chosen.shown)
        val afterUnsubscribe = chosen.copy(podcasts = listOf(english, japanese, old))
        assertEquals(null, afterUnsubscribe.filters.category)
        assertEquals(listOf(english, japanese, old), afterUnsubscribe.shown)
    }

    @Test
    fun hiddenByFiltersOnlyWhenTheLibraryIsNotEmpty() {
        assertTrue(page.copy(requested = ShowFilters(language = "ja", category = "Technology")).hiddenByFilters)
        assertFalse(page.hiddenByFilters)
        assertFalse(page.copy(podcasts = emptyList(), requested = ShowFilters(hasTranscripts = true)).hiddenByFilters)
    }

    @Test
    fun settingsRememberTheLibraryFilters() {
        val filters = ShowFilters(language = "ja", category = "Education", hasTranscripts = true)
        val settings = Settings().withLibraryFilters(filters)
        assertEquals(filters, settings.libraryFilters)
        assertEquals(ShowFilters(), Settings().libraryFilters)
    }
}
