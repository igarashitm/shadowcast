package io.github.igarashitm.shadowcast.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchFiltersTest {
    private val day = 24 * 60 * 60 * 1000L
    private val now = 1_000 * day

    private fun result(
        feed: String,
        genres: List<String> = emptyList(),
        daysAgo: Long? = 10,
        explicit: Boolean = false,
    ) = SearchResult(
        feed,
        "Host",
        "https://example.com/$feed",
        null,
        null,
        genres,
        daysAgo?.let {
            now - it * day
        },
        explicit,
    )

    private val news = result("news", listOf("News", "Daily News"))
    private val tech = result("tech", listOf("Technology"), daysAgo = 200)
    private val japanese = result("nihongo", listOf("Education"))
    private val short = result("origins", listOf("History"), explicit = true)
    private val all = listOf(news, tech, japanese, short)
    private val languages = mapOf(
        news.feedUrl to "en",
        tech.feedUrl to "en",
        japanese.feedUrl to "ja",
        short.feedUrl to null,
    )

    @Test
    fun languageKeepsUnknownResultsAndAllShowsEverything() {
        assertEquals(listOf(news, tech, short), SearchFilters(language = "en").apply(all, languages, now))
        assertEquals(listOf(japanese, short), SearchFilters(language = "ja").apply(all, languages, now))
        assertEquals(all, SearchFilters().apply(all, languages, now))
        assertEquals(all, SearchFilters(language = "en").apply(all, emptyMap(), now))
    }

    @Test
    fun filtersCombineAndKeepAppleOrder() {
        assertEquals(
            listOf(news),
            SearchFilters(language = "en", activeOnly = true, hideExplicit = true).apply(all, languages, now),
        )
        assertEquals(listOf(tech), SearchFilters(category = "Technology").apply(all, languages, now))
        assertEquals(
            emptyList<SearchResult>(),
            SearchFilters(language = "ja", category = "News").apply(all, languages, now),
        )
        assertFalse(SearchFilters.isActive(result("x", daysAgo = null), now))
        assertTrue(SearchFilters.isActive(result("x", daysAgo = 90), now))
    }

    @Test
    fun categoriesComeFromTheResultsMostCommonFirst() {
        val more = result("more", listOf("Technology", "News"))
        assertEquals(
            listOf("News", "Technology", "Daily News", "Education", "History"),
            SearchFilters.categories(all + more),
        )
    }

    @Test
    fun emptyStateNamesTheActiveFilters() {
        val filters = SearchFilters(language = "en", category = "News", activeOnly = true, hideExplicit = true)
        assertEquals(
            "English, News, active in the last 3 months, no explicit shows",
            filters.describe(SearchPage::languageName),
        )
        assertTrue(SearchFilters().isEmpty)
        assertFalse(filters.isEmpty)
    }

    @Test
    fun lowConfidenceAndUnknownLanguagesAreNotGuessed() {
        assertEquals("en", LanguageGuess.of(listOf("en-Latn" to 0.9f, "de" to 0.1f)))
        assertEquals("ja", LanguageGuess.of(listOf("ja" to 0.7f)))
        assertNull(LanguageGuess.of(listOf("en" to 0.5f)))
        assertNull(LanguageGuess.of(listOf(LanguageGuess.UNKNOWN to 1f)))
        assertNull(LanguageGuess.of(emptyList()))
        assertEquals("news. Host", LanguageGuess.textOf(news))
        assertEquals("news", LanguageGuess.textOf(news.copy(author = null)))
    }

    @Test
    fun pageOffersTheStudyLanguageFirstAndExplainsHiddenResults() {
        val page = SearchPage("x", all, languages, SearchFilters(language = "en"), studyLanguage = "en", nowMs = now)
        assertEquals(listOf("en", "ja"), page.languageChoices)
        assertEquals(listOf(news, tech, short), page.shown)
        assertEquals("News", page.categories.first())
        assertFalse(page.hiddenByFilters)

        val none = page.copy(filters = SearchFilters(language = "ja", category = "Technology"))
        assertTrue(none.hiddenByFilters)
        assertFalse(page.copy(results = emptyList()).hiddenByFilters)
        assertEquals(listOf("de", "en", "ja"), page.copy(studyLanguage = "de").languageChoices)
        assertEquals("Japanese", SearchPage.languageName("ja"))
    }
}
