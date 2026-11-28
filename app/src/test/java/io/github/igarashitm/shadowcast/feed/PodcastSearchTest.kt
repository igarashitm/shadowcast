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

class PodcastSearchTest {
    private val json = """
        {"resultCount":4,"results":[
          {"collectionName":"Around the House","artistName":"Linda","feedUrl":"https://example.com/house.xml",
           "artworkUrl100":"https://example.com/100.jpg","artworkUrl600":"https://example.com/600.jpg","trackCount":120,
           "primaryGenreName":"Home & Garden","genres":["Home & Garden","Podcasts","Leisure"],
           "releaseDate":"2026-11-20T08:00:00Z","collectionExplicitness":"notExplicit"},
          {"collectionName":"No feed","artistName":"Apple only"},
          {"trackName":"Track named","feedUrl":"https://example.com/track.xml","trackCount":0,
           "contentAdvisoryRating":"Explicit"},
          {"collectionName":"Around the House again","feedUrl":"https://example.com/house.xml"}
        ]}
    """.trimIndent()

    @Test
    fun parsesResultsWithFeeds() {
        assertEquals(
            listOf(
                SearchResult(
                    "Around the House",
                    "Linda",
                    "https://example.com/house.xml",
                    "https://example.com/600.jpg",
                    120,
                    genres = listOf("Home & Garden", "Leisure"),
                    releasedAt = java.time.Instant.parse("2026-11-20T08:00:00Z").toEpochMilli(),
                    explicit = false,
                ),
                SearchResult("Track named", null, "https://example.com/track.xml", null, null, explicit = true),
            ),
            PodcastSearch.parse(json),
        )
    }

    @Test
    fun sendsOnlyTheSearchText() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(200, headersOf(), json))
            val results = PodcastSearch(OkHttpClient(), server.url("/search").toString()).search("  Around the House ")

            assertEquals(2, results.size)
            val url = server.takeRequest().url
            assertEquals("Around the House", url.queryParameter("term"))
            assertEquals("podcast", url.queryParameter("media"))
            assertEquals(setOf("term", "media", "entity", "limit"), url.queryParameterNames)
        }
    }

    @Test
    fun explainsFailures() = runTest {
        MockWebServer().use { server ->
            server.start()
            val search = PodcastSearch(OkHttpClient(), server.url("/search").toString())
            server.enqueue(MockResponse(503, headersOf()))
            assertEquals(
                "The podcast directory answered 503. Try again later.",
                runCatching { search.search("x") }.exceptionOrNull()?.message,
            )
            server.enqueue(MockResponse(200, headersOf(), "<html>"))
            assertEquals(
                "The podcast directory sent an unexpected answer. Try again later.",
                runCatching { search.search("x") }.exceptionOrNull()?.message,
            )
        }
        val offline = PodcastSearch(OkHttpClient(), "http://localhost:1/search")
        assertEquals(
            "Couldn't reach the podcast directory. Check your connection and try again.",
            runCatching { offline.search("x") }.exceptionOrNull()?.message,
        )
    }

    @Test
    fun tellsAddressesFromSearchWords() {
        assertTrue(PodcastSearch.isAddress("https://feeds.npr.org/510289/podcast.xml"))
        assertTrue(PodcastSearch.isAddress("feeds.bbci.co.uk/podcasts/p02pc9tn.rss"))
        assertFalse(PodcastSearch.isAddress("Around the House"))
        assertFalse(PodcastSearch.isAddress("bbc"))
    }
}
