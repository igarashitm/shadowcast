package io.github.igarashitm.shadowcast.speaker

import io.github.igarashitm.shadowcast.download.AudioDownloader
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerModelStoreTest {
    private val dir: File = Files.createTempDirectory("models").toFile()
    private val downloader = AudioDownloader(OkHttpClient()) { Long.MAX_VALUE }

    private fun store(validate: (File) -> Unit = {}) = SpeakerModelStore(dir, downloader, validate)

    @Test
    fun importsAUsableModel() = runTest {
        val store = store { require(it.readText() == "model") }
        assertEquals(ModelState.Missing, store.custom.value)
        store.import("model".byteInputStream())

        val ready = store.custom.value as ModelState.Ready
        assertEquals("model", ready.file.readText())
        assertEquals(ready.file, store.file(ModelChoice.Custom))
        assertNull(store.file(ModelChoice.Default))
        assertTrue(store(validate = {}).custom.value is ModelState.Ready)
    }

    @Test
    fun rejectsFilesThatArentModels() = runTest {
        val store = store { throw IllegalStateException("bad header") }
        store.import("not a model".byteInputStream())

        val failed = store.custom.value as ModelState.Failed
        assertEquals(ModelFailure.NotSpeakerModel, failed.reason)
        assertFalse(File(dir, SpeakerModels.CUSTOM_FILE).exists())
        assertFalse(File(dir, SpeakerModels.CUSTOM_FILE + ".part").exists())
    }

    @Test
    fun reportsAFileThatCantBeRead() = runTest {
        val store = store()
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("unreadable")
        }
        store.import(broken)

        assertEquals(ModelFailure.Unusable("unreadable"), (store.custom.value as ModelState.Failed).reason)
        assertFalse(File(dir, SpeakerModels.CUSTOM_FILE + ".part").exists())
    }

    @Test
    fun removesTheCustomModel() = runTest {
        val store = store()
        store.import("model".byteInputStream())
        store.deleteCustom()
        assertEquals(ModelState.Missing, store.custom.value)
        assertNull(store.file(ModelChoice.Custom))
    }

    @Test
    fun hashesFiles() {
        val file = File(dir, "abc").apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", SpeakerModelStore.sha256(file))
    }

    @Test
    fun defaultModelIsPinned() {
        assertTrue(SpeakerModels.DEFAULT.url.startsWith("https://github.com/k2-fsa/sherpa-onnx/releases/download/"))
        assertEquals(64, SpeakerModels.DEFAULT.sha256.length)
        assertTrue(SpeakerModels.DEFAULT.attribution.contains("CC BY 4.0"))
    }

    private fun model(url: String, sha256: String) =
        SpeakerModel("test", "Test model", url, sha256, bytes = 5, attribution = "test")

    @Test
    fun downloadsAndVerifiesTheDefaultModel() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(200, headersOf(), "model"))
            val actual = SpeakerModelStore.sha256(File(dir, "m").apply { writeText("model") })
            val store = SpeakerModelStore(dir, downloader, {}, model(server.url("/m.onnx").toString(), actual))
            store.downloadDefault()

            val ready = store.default.value as ModelState.Ready
            assertEquals("model", ready.file.readText())
            assertEquals(ready.file, store.file(ModelChoice.Default))
        }
    }

    @Test
    fun damagedDownloadIsDeleted() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(200, headersOf(), "tampered"))
            val store = SpeakerModelStore(dir, downloader, {}, model(server.url("/m.onnx").toString(), "0".repeat(64)))
            store.downloadDefault()

            val failed = store.default.value as ModelState.Failed
            val reason = failed.reason as ModelFailure.SpeakerDownload
            assertTrue(reason.detail, reason.detail.contains("damaged"))
            assertFalse(File(dir, "test.onnx").exists())
        }
    }

    @Test
    fun unreachableServerIsReported() = runTest {
        val store = SpeakerModelStore(dir, downloader, {}, model("http://localhost:1/m.onnx", "0".repeat(64)))
        store.downloadDefault()
        assertTrue((store.default.value as ModelState.Failed).reason is ModelFailure.SpeakerDownload)
    }
}
