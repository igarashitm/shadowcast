package io.github.igarashitm.shadowcast.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.download.AudioDownloader
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** A model of several files (#93) counts, and goes, as one. */
@RunWith(AndroidJUnit4::class)
class LlmModelStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder("llm") }
    private val store by lazy { LlmModelStore(dir, AudioDownloader(OkHttpClient()) { Long.MAX_VALUE }) }
    private val cat = LlmModels.CAT

    private fun write(file: File, bytes: Long) = RandomAccessFile(file, "rw").use { it.setLength(bytes) }

    @Test
    fun aModelIsInstalledOnlyWithAllItsFiles() {
        for (file in cat.files) {
            assertFalse(store.isDownloaded(cat))
            write(File(dir, file.name), file.bytes)
        }
        assertEquals(setOf(cat.id), store.installed())
        store.delete(cat)
        assertEquals(emptyList<File>(), dir.listFiles().orEmpty().toList())
    }

    @Test
    fun everyFileComesFromAPinnedRevision() {
        for (file in LlmModels.STORED.flatMap { it.files }) {
            assertTrue(file.url, Regex("https://huggingface.co/[^/]+/[^/]+/resolve/[0-9a-f]{40}/.+").matches(file.url))
            assertEquals(64, file.sha256.length)
        }
        assertEquals(530_036_615, cat.downloadBytes)
        assertEquals(730_894_624, LlmModels.LFM.downloadBytes)
    }

    /** Files that aren't the ones the app downloads, here by their contents, aren't taken over; nothing stays behind. */
    @Test
    fun otherFilesOfTheBenchmarkAreDeletedRatherThanAdopted() = runBlocking {
        val old = folder.newFolder("benchmark")
        for (file in cat.files) write(File(old, file.path), if (file.bytes > 10_000_000) 5 else file.bytes)
        store.adoptCat(old)
        assertFalse(old.exists())
        assertFalse(store.isDownloaded(cat))
        store.adoptCat(old)
    }

    @Test
    fun aLicenceToReadFirstIsInTheApp() {
        val assets = ApplicationProvider.getApplicationContext<Context>().assets
        val name = checkNotNull(LlmModels.LFM.licenceText)
        val text = assets.open(name).bufferedReader().use { it.readText() }
        assertTrue(text.startsWith(LlmModels.LFM.licence))
        assertTrue(text.trimEnd().endsWith("END OF TERMS AND CONDITIONS"))
    }
}
