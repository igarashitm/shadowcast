package io.github.igarashitm.shadowcast.download

import io.github.igarashitm.shadowcast.net.Http
import java.io.File
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Headers.Companion.headersOf
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioDownloaderTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val downloader = AudioDownloader(Http.client { it }) { it.usableSpace }
    private val audio = ByteArray(300_000) { (it % 251).toByte() }
    private val noProgress = AudioDownloader.Progress { _, _ -> }

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun target() = File(tmp.root, "show/ep.mp3")

    private fun bytes(code: Int, data: ByteArray, headers: okhttp3.Headers = headersOf()) =
        MockResponse.Builder().code(code).headers(headers).body(Buffer().write(data)).build()

    private suspend fun failure(block: suspend () -> Unit): DownloadException? =
        runCatching { block() }.exceptionOrNull() as? DownloadException

    @Test
    fun downloadsToTargetWithProgress() = runTest {
        server.enqueue(bytes(200, audio))
        val reports = mutableListOf<Pair<Long, Long?>>()

        downloader.download(server.url("/ep.mp3").toString(), target()) { d, t -> reports += d to t }

        assertArrayEquals(audio, target().readBytes())
        assertFalse(AudioDownloader.partFile(target()).exists())
        assertEquals(0L to 300_000L, reports.first())
        assertEquals(300_000L to 300_000L, reports.last())
    }

    @Test
    fun resumesWithRange() = runTest {
        AudioDownloader.partFile(target()).apply { parentFile?.mkdirs() }.writeBytes(audio.copyOfRange(0, 100_000))
        server.enqueue(
            bytes(206, audio.copyOfRange(100_000, 300_000), headersOf("Content-Range", "bytes 100000-299999/300000")),
        )

        downloader.download(server.url("/ep.mp3").toString(), target(), progress = noProgress)

        assertEquals("bytes=100000-", server.takeRequest().headers["Range"])
        assertArrayEquals(audio, target().readBytes())
    }

    @Test
    fun startsOverWhenServerIgnoresRange() = runTest {
        AudioDownloader.partFile(target()).apply { parentFile?.mkdirs() }.writeBytes(ByteArray(50_000))
        server.enqueue(bytes(200, audio))

        downloader.download(server.url("/ep.mp3").toString(), target(), progress = noProgress)

        assertArrayEquals(audio, target().readBytes())
    }

    @Test
    fun keepsPartialFileWhenConnectionDrops() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body(Buffer().write(audio))
                .onResponseBody(SocketEffect.ShutdownConnection).build(),
        )

        val error = failure { downloader.download(server.url("/ep.mp3").toString(), target(), progress = noProgress) }

        assertTrue(error?.retryable == true)
        assertFalse(target().exists())
    }

    @Test
    fun classifiesServerErrors() = runTest {
        server.enqueue(MockResponse(503, headersOf()))
        server.enqueue(MockResponse(404, headersOf()))

        val retryable = failure { downloader.download(server.url("/a").toString(), target(), progress = noProgress) }
        val permanent = failure { downloader.download(server.url("/b").toString(), target(), progress = noProgress) }

        assertTrue(retryable?.retryable == true)
        assertFalse(permanent?.retryable ?: true)
        assertEquals(DownloadError.ServerBusy(503), retryable?.reason)
        assertEquals(DownloadError.Gone(404), permanent?.reason)
    }

    @Test
    fun refusesWhenSpaceWouldRunOut() = runTest {
        server.enqueue(bytes(200, audio))

        val error = failure {
            downloader.download(
                server.url("/ep.mp3").toString(),
                target(),
                minFreeBytes = Long.MAX_VALUE / 2,
                progress = noProgress,
            )
        }

        assertFalse(error?.retryable ?: true)
        assertTrue(error?.reason is DownloadError.NoSpace)
        assertFalse(target().exists())
    }

    @Test
    fun rejectsEmptyFiles() = runTest {
        server.enqueue(MockResponse(200, headersOf(), ""))

        val error = failure { downloader.download(server.url("/ep.mp3").toString(), target(), progress = noProgress) }

        assertFalse(error?.retryable ?: true)
        assertNull(target().takeIf { it.exists() })
    }
}
