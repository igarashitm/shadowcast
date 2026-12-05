package io.github.igarashitm.shadowcast.feed

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShowFiltersTest {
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

    private fun shown(filters: ShowFilters, guesses: Map<String, String?> = languages) =
        filters.apply(all, now) { it.facts(guesses[it.feedUrl]) }

    @Test
    fun languageKeepsUnknownShowsAndAllShowsEverything() {
        assertEquals(listOf(news, tech, short), shown(ShowFilters(language = "en")))
        assertEquals(listOf(japanese, short), shown(ShowFilters(language = "ja")))
        assertEquals(all, shown(ShowFilters()))
        assertEquals(all, shown(ShowFilters(language = "en"), emptyMap()))
    }

    @Test
    fun filtersCombineAndKeepTheListOrder() {
        assertEquals(listOf(news), shown(ShowFilters(language = "en", activeOnly = true, hideExplicit = true)))
        assertEquals(listOf(tech), shown(ShowFilters(category = "Technology")))
        assertEquals(emptyList<SearchResult>(), shown(ShowFilters(language = "ja", category = "News")))
        assertFalse(ShowFilters.isActive(null, now))
        assertTrue(ShowFilters.isActive(now - 90 * day, now))
    }

    @Test
    fun hasTranscriptsKeepsOnlyShowsThatLinkThem() {
        val with = ShowFacts("en", emptyList(), hasTranscripts = true)
        val without = ShowFacts("en", emptyList())
        assertTrue(ShowFilters(hasTranscripts = true).matches(with, now))
        assertFalse(ShowFilters(hasTranscripts = true).matches(without, now))
        assertTrue(ShowFilters().matches(without, now))
    }

    @Test
    fun categoriesComeFromTheShowsMostCommonFirst() {
        val more = result("more", listOf("Technology", "News"))
        assertEquals(
            listOf("News", "Technology", "Daily News", "Education", "History"),
            ShowFilters.categories((all + more).map { it.facts(null) }),
        )
    }

    @Test
    fun languageChipsStartWithTheStudyLanguage() {
        val facts = all.map { it.facts(languages[it.feedUrl]) }
        assertEquals(listOf("en", "ja"), ShowFilters.languages(facts, "en"))
        assertEquals(listOf("de", "en", "ja"), ShowFilters.languages(facts, "de"))
    }

    @Test
    fun emptyStateNamesTheActiveFilters() {
        val filters =
            ShowFilters(
                language = "en",
                category = "News",
                activeOnly = true,
                hideExplicit = true,
                hasTranscripts = true,
            )
        assertTrue(ShowFilters().isEmpty)
        assertFalse(filters.isEmpty)
        assertEquals("Japanese", ShowFilters.languageName("ja", Locale.ENGLISH))
        assertEquals("日本語", ShowFilters.languageName("ja", Locale.JAPANESE))
    }

    @Test
    fun baseLanguagesAsFeedsWriteThem() {
        assertEquals("en", ShowFilters.baseLanguage("en-US"))
        assertEquals("en", ShowFilters.baseLanguage(" EN_us "))
        assertEquals("ja", ShowFilters.baseLanguage("ja"))
        assertNull(ShowFilters.baseLanguage(""))
        assertNull(ShowFilters.baseLanguage(null))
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
    fun searchPageShowsFilteredResultsAndExplainsHiddenOnes() {
        val page = SearchPage("x", all, languages, ShowFilters(language = "en"), studyLanguage = "en", nowMs = now)
        assertEquals(listOf("en", "ja"), page.languageChoices)
        assertEquals(listOf(news, tech, short), page.shown)
        assertEquals(ShowFilters.TOP_LEVEL_CATEGORIES, page.categories.take(ShowFilters.TOP_LEVEL_CATEGORIES.size))
        assertFalse(page.hiddenByFilters)
        assertTrue(page.copy(filters = ShowFilters(language = "ja", category = "Technology")).hiddenByFilters)
        assertFalse(page.copy(results = emptyList()).hiddenByFilters)
    }

    @Test
    fun aChartIsNotFilteredByItsOwnCategory() {
        val page = SearchPage("", all, languages, ShowFilters(category = "Arts"), studyLanguage = "en", nowMs = now)
        assertTrue(page.hiddenByFilters)
        val chart = page.copy(chart = ChartPage("Arts", "us"))
        assertEquals(all, chart.shown)
        assertEquals(
            listOf(news, tech, short),
            chart.copy(filters = ShowFilters(category = "Arts", language = "en")).shown,
        )
    }

    @Test
    fun searchCategoriesKeepTheTopLevelInPlaceAndAddFoundSubcategoriesByCount() {
        val top = ShowFilters.TOP_LEVEL_CATEGORIES
        assertEquals("before any search", top, ShowFilters.searchCategories(emptyList()))
        assertEquals(19, top.size)
        val shows = listOf(
            ShowFacts("en", listOf("Technology", "Tech News")),
            ShowFacts("en", listOf("News", "Tech News", "Daily News")),
            ShowFacts("en", listOf("Science", "Daily News")),
            ShowFacts("en", listOf("Language Learning")),
            ShowFacts("en", listOf("Daily News")),
        )
        assertEquals(
            top + listOf("Daily News", "Tech News", "Language Learning"),
            ShowFilters.searchCategories(shows),
        )
    }

    @Test
    fun aCategoryWithNothingTypedShowsItsChartAndClearingItGoesBack() {
        val empty = SearchPage("", emptyList(), emptyMap(), ShowFilters(), studyLanguage = "en", nowMs = 0)
        val arts = ShowFilters(category = "Arts")
        assertEquals(ChartChange.Show("Arts"), empty.chartChange(arts, typed = false))
        val showingArts = empty.copy(chart = ChartPage("Arts", "us"))
        assertEquals("the same chart", ChartChange.Keep, showingArts.chartChange(arts, typed = false))
        assertEquals(
            ChartChange.Show("Comedy"),
            showingArts.chartChange(ShowFilters(category = "Comedy"), typed = false),
        )
        assertEquals(ChartChange.Clear, showingArts.chartChange(ShowFilters(), typed = false))
        assertEquals(
            "no chart to clear",
            ChartChange.Keep,
            empty.chartChange(ShowFilters(language = "ja"), typed = false),
        )
    }

    @Test
    fun aSearchKeepsItsResultsWhenTheCategoryChanges() {
        val searched = SearchPage("idioms", emptyList(), emptyMap(), ShowFilters(), studyLanguage = "en", nowMs = 0)
        assertEquals(ChartChange.Keep, searched.chartChange(ShowFilters(category = "Arts"), typed = false))
        val empty = searched.copy(query = "")
        assertEquals("typing", ChartChange.Keep, empty.chartChange(ShowFilters(category = "Arts"), typed = true))
    }
}
