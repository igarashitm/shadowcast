package io.github.igarashitm.shadowcast.net

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class HttpTest {
    private val server = MockWebServer()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    @Test
    fun upgradesHttpToHttps() {
        assertEquals("https://example.com/a?b=1".toHttpUrl(), Http.toHttps("http://example.com/a?b=1".toHttpUrl()))
        assertEquals("https://example.com:8080/a".toHttpUrl(), Http.toHttps("http://example.com:8080/a".toHttpUrl()))
        assertEquals("https://example.com/a".toHttpUrl(), Http.toHttps("https://example.com/a".toHttpUrl()))
    }

    @Test
    fun keepsHttpWhereCleartextIsPermitted() {
        val local = "http://10.0.2.2:8000/feed.xml".toHttpUrl()
        assertEquals(local, Http.toHttps(local) { it == "10.0.2.2" })
        assertEquals(
            "https://example.com/a".toHttpUrl(),
            Http.toHttps("http://example.com/a".toHttpUrl()) { it == "10.0.2.2" },
        )
    }

    @Test
    fun passesEveryHopThroughUpgrade() {
        val seen = mutableListOf<String>()
        val client = Http.client { url -> url.also { seen += it.encodedPath } }
        server.enqueue(MockResponse(302, headersOf("Location", "/hop1")))
        server.enqueue(MockResponse(301, headersOf("Location", server.url("/hop2").toString())))
        server.enqueue(MockResponse(200, headersOf(), "audio"))

        client.newCall(Request.Builder().url(server.url("/start")).build()).execute().use { response ->
            assertEquals("audio", response.body.string())
            assertEquals(
                listOf(301, 302),
                generateSequence(response.priorResponse) {
                    it.priorResponse
                }.map { it.code }.toList(),
            )
        }
        assertEquals(listOf("/start", "/hop1", "/hop2"), seen)
        assertEquals(Http.USER_AGENT, server.takeRequest().headers["User-Agent"])
    }

    @Test
    fun rewritesRedirectTargets() {
        val client = Http.client { url ->
            if (url.encodedPath == "/cleartext") url.newBuilder().encodedPath("/secure").build() else url
        }
        server.enqueue(MockResponse(302, headersOf("Location", "/cleartext")))
        server.enqueue(MockResponse(200, headersOf(), "ok"))

        client.newCall(Request.Builder().url(server.url("/start")).build()).execute().use { it.body.string() }

        server.takeRequest()
        assertEquals("/secure", server.takeRequest().url.encodedPath)
    }

    @Test
    fun stopsRedirectLoops() {
        val client = Http.client { it }
        repeat(11) { server.enqueue(MockResponse(302, headersOf("Location", "/loop"))) }

        assertThrows(java.net.ProtocolException::class.java) {
            client.newCall(Request.Builder().url(server.url("/loop")).build()).execute()
        }
    }
}
