package io.github.igarashitm.shadowcast.feed

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastIndexSearchTest {
    private val json = """
        {"status": "true", "feeds": [
          {"title": "Healthy Tech", "url": "https://example.com/feed.xml", "author": "", "ownerName": "Owner",
           "artwork": "https://example.com/a.jpg", "language": "en-gb", "categories": {"29": "Health", "102": "Technology"},
           "episodeCount": 12, "newestItemPubdate": 1764151200, "explicit": true},
          {"title": "Dead", "url": "https://example.com/dead.xml", "dead": 1},
          {"title": "No feed", "url": ""}
        ]}
    """.trimIndent()

    @Test
    fun requestsAreSignedWithTheSha1OfKeySecretAndTime() {
        assertEquals(
            listOf(
                "X-Auth-Key" to "KEY123",
                "X-Auth-Date" to "1700000000",
                "Authorization" to "ba3aa7b676e968751bfc0773e46701fd09259b31",
            ),
            PodcastIndexSearch.authHeaders("KEY123", "SECRET456", 1_700_000_000),
        )
    }

    @Test
    fun aBuildWithoutCredentialsHasNoPodcastIndex() {
        assertFalse(PodcastIndexSearch.isAvailable("", ""))
        assertFalse(PodcastIndexSearch.isAvailable("key", " "))
        assertTrue(PodcastIndexSearch.isAvailable("key", "secret"))
    }

    @Test
    fun resultsGetAppleCategoryNamesAndTheFeedsLanguage() {
        val results = PodcastIndexSearch.parse(json)
        assertEquals(1, results.size)
        val show = results.single()
        assertEquals("Owner", show.author)
        assertEquals("en", show.language)
        assertEquals(listOf("Health & Fitness", "Technology", "Health"), show.genres)
        assertEquals(1_764_151_200_000L, show.releasedAt)
        assertTrue(show.explicit)
    }

    @Test
    fun appleCategoriesAskForEachOfTheirWords() {
        assertEquals("Health,Fitness", PodcastIndexSearch.categoryParameter("Health & Fitness"))
        assertEquals("Technology", PodcastIndexSearch.categoryParameter("Technology"))
        assertEquals("True Crime", PodcastIndexSearch.categoryParameter("True Crime"))
    }

    @Test
    fun searchAndTrendingSendOnlyWordsOrCategoryAndLanguage() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(200, headersOf(), json))
            server.enqueue(MockResponse(200, headersOf(), json))
            val index = PodcastIndexSearch(
                OkHttpClient(),
                "KEY123",
                "SECRET456",
                server.url("/api/1.0").toString(),
                nowMs = { 1_700_000_000_500 },
            )
            assertEquals(1, index.search(" softw ").size)
            val search = server.takeRequest()
            assertEquals("/api/1.0/search/byterm", search.url.encodedPath)
            assertEquals("softw", search.url.queryParameter("q"))
            assertEquals(setOf("q", "max"), search.url.queryParameterNames)
            assertEquals("ba3aa7b676e968751bfc0773e46701fd09259b31", search.headers["Authorization"])
            assertEquals("1700000000", search.headers["X-Auth-Date"])

            index.trending("Health & Fitness", "en")
            val trending = server.takeRequest().url
            assertEquals("/api/1.0/podcasts/trending", trending.encodedPath)
            assertEquals("Health,Fitness", trending.queryParameter("cat"))
            assertEquals("en", trending.queryParameter("lang"))
            assertEquals(setOf("max", "lang", "cat"), trending.queryParameterNames)
        }
    }
}
