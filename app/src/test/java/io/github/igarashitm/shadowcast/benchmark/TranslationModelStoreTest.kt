package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.download.AudioDownloader
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Model files picked on the device for the translation benchmark (#88): what's kept, under which name. */
class TranslationModelStoreTest {
    private val root: File = Files.createTempDirectory("translation-models").toFile()
    private val store = TranslationModelStore(root, AudioDownloader(OkHttpClient()) { Long.MAX_VALUE })
    private val model = TranslationModel.ELAN_EN_JA

    private fun pick(name: String, text: String = name) = runBlocking {
        store.import(model, name, text.byteInputStream())
    }

    @Test
    fun aModelIsReadyOnceAllItsFilesArePicked() {
        assertEquals(model.files.map { it.name }, store.missing(model))
        assertEquals("encoder_model.onnx", pick("encoder_model_quantized.onnx", "weights"))
        for (name in listOf("decoder_model_merged.onnx", "source.spm", "target.spm", "vocab.json")) pick(name)
        assertEquals(listOf("config.json"), store.missing(model))
        pick("config.json")
        assertTrue(store.isReady(model))
        assertEquals("weights", File(store.dir(model), "encoder_model.onnx").readText())
    }

    @Test
    fun aFileTheModelDoesntUseIsSkipped() {
        assertNull(pick("ATTRIBUTION.txt"))
        assertFalse(File(store.dir(model), "ATTRIBUTION.txt").exists())
    }

    @Test
    fun pickingAgainReplacesTheFileAndDeleteRemovesTheModel() {
        pick("vocab.json", "old")
        pick("vocab.json", "new")
        assertEquals("new", File(store.dir(model), "vocab.json").readText())
        store.delete(model)
        assertEquals(model.files.size, store.missing(model).size)
        assertFalse(store.isReady(TranslationModel.ELAN_JA_EN))
    }

    @Test
    fun aRuntimesCacheGoesWithItsModel() {
        val cat = TranslationModel.CAT_INT4
        val file = cat.files.single().name
        fun load() = runBlocking { store.import(cat, file, "weights".byteInputStream()) }
        load()
        assertEquals(emptyList<File>(), store.caches(cat))
        val cache = File(store.dir(cat), "${file}_123_7.xnnpack_cache").apply { writeText("prepared") }
        assertEquals(listOf(cache), store.caches(cat))
        load()
        assertFalse("a replaced model's cache is stale", cache.exists())
        cache.writeText("prepared")
        store.delete(cat)
        assertFalse(cache.exists())
    }

    /** A store whose downloads never reach the network: every request gets [body], and is counted. */
    private fun offline(body: String, requests: MutableList<String>) = TranslationModelStore(
        root,
        AudioDownloader(
            OkHttpClient.Builder().addInterceptor { chain ->
                requests += chain.request().url.toString()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }.build(),
        ) { Long.MAX_VALUE },
    )

    @Test
    fun aDamagedDownloadIsRefusedAndNothingOfItIsKept() {
        val requests = mutableListOf<String>()
        val store = offline("not the model", requests)
        val failed = runCatching { runBlocking { store.download(TranslationModel.M2M100) { _, _ -> } } }
        assertTrue(failed.exceptionOrNull()?.message.orEmpty(), failed.exceptionOrNull() is IOException)
        assertTrue(failed.exceptionOrNull()?.message.orEmpty().contains("damaged"))
        assertEquals(1, requests.size)
        assertTrue(requests.single().contains(TranslationModel.M2M100_REVISION))
        assertEquals(emptyList<String>(), store.dir(TranslationModel.M2M100).listFiles().orEmpty().map { it.name })
        assertFalse(store.isReady(TranslationModel.M2M100))
    }

    @Test
    fun filesAlreadyThereAreNotDownloadedAgain() {
        val requests = mutableListOf<String>()
        val store = offline("unused", requests)
        val dir = store.dir(TranslationModel.M2M100).apply { mkdirs() }
        for (file in TranslationModel.M2M100.files) File(dir, file.name).writeText("kept")
        runBlocking { store.download(TranslationModel.M2M100) { _, _ -> } }
        assertEquals(emptyList<String>(), requests)
    }

    @Test
    fun elanMtCantBeDownloaded() {
        val requests = mutableListOf<String>()
        val failed = runCatching { runBlocking { offline("x", requests).download(model) { _, _ -> } } }
        assertTrue(failed.exceptionOrNull()?.message.orEmpty().contains("load its files instead"))
        assertEquals(emptyList<String>(), requests)
    }
}
