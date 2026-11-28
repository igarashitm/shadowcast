package io.github.igarashitm.shadowcast.feed

import java.io.IOException
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ChaptersTest {
    @Test
    fun parsesChaptersInOrderAndHidesNonTocOnes() {
        val chapters = Chapters.parse(
            """{"version":"1.2.0","chapters":[
                {"startTime":95.5,"title":"Main topic","url":"https://example.com/topic"},
                {"startTime":0,"title":" Intro "},
                {"startTime":30,"title":"Sponsor","toc":false},
                {"startTime":600,"url":"javascript:x()"}]}""",
        )
        assertEquals(
            listOf(
                Chapter(0, "Intro", null),
                Chapter(95_500, "Main topic", "https://example.com/topic"),
                Chapter(600_000, "Untitled chapter", null),
            ),
            chapters,
        )
    }

    @Test
    fun loadsFromServerAndReportsFailures() = runTest {
        MockWebServer().use { server ->
            server.start()
            val chapters = Chapters(OkHttpClient())
            server.enqueue(MockResponse(200, headersOf(), """{"chapters":[{"startTime":1,"title":"A"}]}"""))
            assertEquals(listOf(Chapter(1_000, "A", null)), chapters.load(server.url("/c.json").toString()))

            server.enqueue(MockResponse(500, headersOf()))
            assertEquals(
                "The chapters server answered 500",
                runCatching { chapters.load(server.url("/c.json").toString()) }.exceptionOrNull()?.message,
            )

            server.enqueue(MockResponse(200, headersOf(), "nope"))
            val error = runCatching { chapters.load(server.url("/c.json").toString()) }.exceptionOrNull()
            assertEquals("Couldn't read the chapters file", error?.message)
            assertEquals(IOException::class.java, error?.javaClass)
        }
    }

    @Test
    fun missingListIsAnError() {
        assertThrows(Exception::class.java) { Chapters.parse("{}") }
    }
}
