package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.download.AudioDownloader
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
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
}
