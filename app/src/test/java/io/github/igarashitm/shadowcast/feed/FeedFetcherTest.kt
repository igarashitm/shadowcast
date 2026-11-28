package io.github.igarashitm.shadowcast.feed

import io.github.igarashitm.shadowcast.net.Http
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.kxml2.io.KXmlParser

class FeedFetcherTest {
    private val server = MockWebServer()
    private val fetcher = FeedFetcher(Http.client(upgrade = { it }), FeedParser { KXmlParser() })

    private val feedXml = """
        <rss version="2.0"><channel><title>Test</title>
        <item><guid>1</guid><title>One</title></item>
        </channel></rss>
    """.trimIndent()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun url(path: String = "/feed") = server.url(path).toString()

    @Test
    fun fetchesAndParsesWithValidators() = runTest {
        server.enqueue(
            MockResponse(200, headersOf("ETag", "\"v1\"", "Last-Modified", "Tue, 25 Nov 2026 06:00:00 GMT"), feedXml),
        )

        val result = fetcher.fetch(url()) as FetchResult.Fetched

        assertEquals("Test", result.feed.title)
        assertEquals(FeedValidators("\"v1\"", "Tue, 25 Nov 2026 06:00:00 GMT"), result.validators)
        assertNull(result.movedTo)
        val request = server.takeRequest()
        assertEquals(Http.USER_AGENT, request.headers["User-Agent"])
        assertNull(request.headers["If-None-Match"])
        assertNull(request.headers["Cookie"])
    }

    @Test
    fun sendsValidatorsAndHandlesNotModified() = runTest {
        server.enqueue(MockResponse(304, headersOf()))

        val result = fetcher.fetch(url(), FeedValidators("\"v1\"", "Tue, 25 Nov 2026 06:00:00 GMT"))

        assertEquals(FetchResult.NotModified, result)
        val request = server.takeRequest()
        assertEquals("\"v1\"", request.headers["If-None-Match"])
        assertEquals("Tue, 25 Nov 2026 06:00:00 GMT", request.headers["If-Modified-Since"])
    }

    @Test
    fun reportsPermanentRedirects() = runTest {
        server.enqueue(MockResponse(301, headersOf("Location", "/moved")))
        server.enqueue(MockResponse(308, headersOf("Location", "/final")))
        server.enqueue(MockResponse(200, headersOf(), feedXml))

        val result = fetcher.fetch(url()) as FetchResult.Fetched

        assertEquals(url("/final"), result.movedTo)
    }

    @Test
    fun ignoresTemporaryRedirects() = runTest {
        server.enqueue(MockResponse(301, headersOf("Location", "/moved")))
        server.enqueue(MockResponse(302, headersOf("Location", "/elsewhere")))
        server.enqueue(MockResponse(200, headersOf(), feedXml))

        val result = fetcher.fetch(url()) as FetchResult.Fetched

        assertNull(result.movedTo)
    }

    @Test
    fun explainsHttpErrors() = runTest {
        for ((code, hint) in listOf(
            404 to "doesn't exist",
            403 to "refused",
            503 to "server has a problem",
            418 to "Check",
        )) {
            server.enqueue(MockResponse(code, headersOf()))
            val error = runCatching { fetcher.fetch(url()) }.exceptionOrNull()
            assertTrue("$code: ${error?.message}", error is FeedException && error.message.orEmpty().contains(hint))
        }
    }

    @Test
    fun rejectsNonFeedContent() = runTest {
        server.enqueue(MockResponse(200, headersOf("Content-Type", "text/html"), "<html><body>Hi</body></html>"))

        val error = runCatching { fetcher.fetch(url()) }.exceptionOrNull()

        assertEquals(FeedParser.NOT_A_FEED, error?.message)
    }

    @Test
    fun explainsUnreachableServers() {
        val unreachable = url()
        server.close()
        val error = assertThrows(FeedException::class.java) {
            kotlinx.coroutines.runBlocking { fetcher.fetch(unreachable) }
        }
        assertTrue(error.message.orEmpty().startsWith("Couldn't reach"))
    }
}
