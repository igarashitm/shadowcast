package io.github.igarashitm.shadowcast.transcript

import java.io.IOException
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class PublisherTranscriptsTest {
    private val server = MockWebServer()
    private val transcripts = PublisherTranscripts(OkHttpClient())

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private suspend fun failure(type: String = "text/vtt"): String = try {
        transcripts.load(server.url("/t").toString(), type)
        fail("expected a failure")
        ""
    } catch (e: IOException) {
        e.message.orEmpty()
    }

    @Test
    fun loadsVtt() = runTest {
        server.enqueue(MockResponse(200, headersOf(), "WEBVTT\n\n00:01.000 --> 00:02.000\nHello there\n"))
        val loaded = transcripts.load(server.url("/t.vtt").toString(), "text/vtt")

        assertEquals("Publisher (WebVTT)", loaded.engine)
        assertEquals(listOf("Hello", "there"), loaded.segments.single().words.map { it.text })
    }

    @Test
    fun reportsServerErrors() = runTest {
        server.enqueue(MockResponse(404, headersOf()))
        assertEquals("The transcript server answered 404", failure())
    }

    @Test
    fun reportsUnreadableFiles() = runTest {
        server.enqueue(MockResponse(200, headersOf(), "{not json"))
        assertTrue(failure("application/json").startsWith("Couldn't read the JSON transcript"))
    }

    @Test
    fun rejectsUntimedTypes() = runTest {
        assertEquals("Unsupported transcript type text/html", failure("text/html"))
    }

    @Test
    fun rejectsHugeFiles() = runTest {
        server.enqueue(MockResponse(200, headersOf(), "x".repeat(5 * 1024 * 1024 + 10)))
        assertEquals("The transcript is larger than 5 MB", failure())
    }

    @Test
    fun loadsUntimedHtmlAsParagraphs() = runTest {
        server.enqueue(MockResponse(200, headersOf(), "<cite>Jerod Santo:</cite><p>Welcome to the show.</p>"))
        val paragraphs = transcripts.loadText(server.url("/transcript").toString(), "text/html")

        assertEquals(listOf(TranscriptParagraph("Jerod Santo", "Welcome to the show.")), paragraphs)
    }

    @Test
    fun untimedTranscriptsWithoutTextOrOfTheWrongTypeFail() = runTest {
        server.enqueue(MockResponse(200, headersOf(), "<html><body></body></html>"))
        val empty = try {
            transcripts.loadText(server.url("/t").toString(), "text/html")
            ""
        } catch (e: IOException) {
            e.message.orEmpty()
        }
        assertTrue(empty, empty.contains("has no text"))
        val wrong = try {
            transcripts.loadText(server.url("/t").toString(), "text/vtt")
            ""
        } catch (e: IOException) {
            e.message.orEmpty()
        }
        assertTrue(wrong, wrong.startsWith("Unsupported transcript type"))
    }
}
