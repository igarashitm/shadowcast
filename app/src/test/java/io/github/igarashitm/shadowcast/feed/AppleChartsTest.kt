package io.github.igarashitm.shadowcast.feed

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleChartsTest {
    private fun entry(id: String) =
        """{"im:name": {"label": "Show $id"}, "id": {"label": "https://podcasts.apple.com/id$id", "attributes": {"im:id": "$id"}}}"""

    private val chart = """{"feed": {"entry": [${entry("111")}, ${entry("222")}, ${entry("333")}]}}"""

    private val lookup = """
        {"resultCount": 2, "results": [
          {"collectionId": 333, "collectionName": "Third", "feedUrl": "https://example.com/3", "releaseDate": "2026-11-24T14:53:00Z",
           "primaryGenreName": "Technology", "genres": ["Technology", "Podcasts"]},
          {"collectionId": 111, "collectionName": "First", "feedUrl": "https://example.com/1"},
          {"collectionId": 222, "collectionName": "No feed"}
        ]}
    """.trimIndent()

    @Test
    fun theCountryFollowsTheStudyLanguage() {
        assertEquals("us", AppleCharts.countryFor("en"))
        assertEquals("jp", AppleCharts.countryFor("ja"))
        assertEquals("br", AppleCharts.countryFor("pt-PT"))
        assertEquals("kr", AppleCharts.countryFor("ko"))
        assertEquals("unknown languages fall back to the US", "us", AppleCharts.countryFor("eo"))
        assertTrue(AppleCharts.COUNTRIES.containsAll(listOf("us", "jp", "gb")))
    }

    @Test
    fun everyTopLevelCategoryHasAGenreId() {
        assertEquals(ShowFilters.TOP_LEVEL_CATEGORIES.toSet(), AppleCharts.GENRE_IDS.keys)
        assertEquals(1318, AppleCharts.GENRE_IDS["Technology"])
        assertEquals(19, AppleCharts.GENRE_IDS.values.toSet().size)
    }

    @Test
    fun aChartListsItsIdsInOrderEvenWithOneEntry() {
        assertEquals(listOf("111", "222", "333"), AppleCharts.parseChart(chart))
        assertEquals(listOf("9"), AppleCharts.parseChart("""{"feed": {"entry": ${entry("9")}}}"""))
        assertEquals(emptyList<String>(), AppleCharts.parseChart("""{"feed": {}}"""))
    }

    @Test
    fun lookedUpShowsKeepTheirChartRankAndThoseWithoutAFeedGo() {
        val ranked = AppleCharts.ranked(AppleCharts.parseChart(chart), AppleCharts.parseLookup(lookup))
        assertEquals(listOf("First", "Third"), ranked.map { it.title })
        assertEquals(listOf(1, 3), ranked.map { it.chartRank })
        assertEquals(listOf("Technology"), ranked[1].genres)
    }

    @Test
    fun oneChartAndOneBatchedLookupWithOnlyCountryAndGenre() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(200, headersOf(), chart))
            server.enqueue(MockResponse(200, headersOf(), lookup))
            val shows = AppleCharts(OkHttpClient(), server.url("").toString().trimEnd('/')).top("Technology", "jp")
            assertEquals(2, shows.size)
            assertEquals("/jp/rss/toppodcasts/limit=200/genre=1318/json", server.takeRequest().url.encodedPath)
            val lookupUrl = server.takeRequest().url
            assertEquals("/lookup", lookupUrl.encodedPath)
            assertEquals("111,222,333", lookupUrl.queryParameter("id"))
            assertEquals(setOf("country", "id"), lookupUrl.queryParameterNames)
        }
    }
}
