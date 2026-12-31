package io.github.igarashitm.shadowcast.asr

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.ai.LlmModelStore
import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.download.AudioDownloader
import java.io.File
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** Models dropped from the benchmarks leave no files behind, and nothing else is touched. */
@RunWith(AndroidJUnit4::class)
class RemovedModelsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val downloader = AudioDownloader(OkHttpClient()) { Long.MAX_VALUE }

    private fun write(path: String) = File(folder.root, path).apply {
        parentFile?.mkdirs()
        writeText("x")
    }

    private fun files() = folder.root.walk().filter { it.isFile }.map { it.name to it.parentFile?.name }.toSet()

    @Test
    fun onlyTheRemovedSpeechModelsAreDeleted() {
        val kept = AsrModels.ALL.map { it.id } + "something-else"
        for (id in kept + AsrModels.REMOVED) write("$id/tokens.txt")
        write("whisper-tiny-en/tiny.en-encoder.int8.onnx.part")
        val store = AsrModelStore(folder.root, downloader)
        store.deleteRemoved()
        store.deleteRemoved()
        assertEquals(kept.toSet(), folder.root.list().orEmpty().toSet())
        assertEquals(kept.size, files().size)
        assertTrue(AsrModels.ALL.none { it.id in AsrModels.REMOVED })
    }

    @Test
    fun onlyTheRemovedLanguageModelIsDeleted() {
        val kept = LlmModels.ALL.map { it.file } + "custom.litertlm"
        for (name in kept + LlmModels.REMOVED_FILES) write(name)
        write(LlmModels.REMOVED_FILES.first() + ".part")
        LlmModelStore(folder.root, downloader).deleteRemoved()
        assertEquals(kept.toSet(), folder.root.list().orEmpty().toSet())
        assertTrue(LlmModels.ALL.none { it.file in LlmModels.REMOVED_FILES })
    }
}
