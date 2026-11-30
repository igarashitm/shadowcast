package io.github.igarashitm.shadowcast.feed

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FyydSearchTest {
    private val json = """
        {"status": 1, "msg": "ok", "data": [
          {"title": "Software Engineering Daily", "xmlURL": "https://softwareengineeringdaily.com/feed/podcast/",
           "imgURL": "https://example.com/sed.png", "language": "en-US", "categories": [155, 162, 203, 9999],
           "lastpub": "2026-11-26T11:00:00+01:00", "episode_count": 1983, "author": "Software Engineering Daily"},
          {"title": "No feed", "xmlURL": ""},
          {"title": "Untitled language", "xmlURL": "https://example.com/feed", "language": null}
        ]}
    """.trimIndent()

    @Test
    fun resultsCarryLanguageAndCategoriesByAppleName() {
        val results = FyydSearch.parse(json)
        assertEquals(2, results.size)
        val sed = results.first()
        assertEquals("Software Engineering Daily", sed.title)
        assertEquals("en", sed.language)
        assertEquals(listOf("News", "Tech News", "Technology"), sed.genres)
        assertEquals(1983, sed.episodeCount)
        assertEquals(1_795_687_200_000L, sed.releasedAt)
        assertNull(results[1].language)
    }

    @Test
    fun onlyTheWordsAreSent() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(200, headersOf(), json))
            val results = FyydSearch(OkHttpClient(), server.url("/0.2/search/podcast").toString()).search(" softw ")
            assertEquals(2, results.size)
            val url = server.takeRequest().url
            assertEquals("softw", url.queryParameter("term"))
            assertEquals(setOf("term", "count"), url.queryParameterNames)
        }
    }
}
