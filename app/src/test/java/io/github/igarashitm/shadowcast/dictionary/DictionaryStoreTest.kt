package io.github.igarashitm.shadowcast.dictionary

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.download.AudioDownloader
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupRequest
import io.github.igarashitm.shadowcast.speaker.ModelState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * The installed dictionary packs (#50) on Android's SQLite, with the fixture packs: loading from a
 * file (plain or gzipped), finding entries through the routes, the form table the example check
 * uses for irregular forms (9776e50), and deleting.
 */
@RunWith(AndroidJUnit4::class)
class DictionaryStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder("dictionaries") }

    private fun store() = DictionaryStore(dir, AudioDownloader(OkHttpClient()) { Long.MAX_VALUE }) {
        throw IOException("no network in tests")
    }

    private fun fixture(id: String) = File("src/test/resources/dictionary/$id.sqlite").readBytes()

    private fun request(expression: String, answer: LookupLanguage = LookupLanguage.ENGLISH) =
        LookupRequest(expression, "You'll $expression it.", null, LookupLanguage.ENGLISH, answer)

    @Test
    fun aLoadedPackIsInstalledUnderItsOwnIdAndRemembered() = runBlocking {
        val store = store()
        assertEquals("en-en", store.load(ByteArrayInputStream(fixture("en-en"))))
        assertEquals(setOf("en-en"), store.installed())
        assertTrue(store.states.value["en-en"] is ModelState.Ready)
        val origin = store.installedInfo.value.getValue("en-en")
        assertNull("loaded from a file, not a release", origin.release)
        assertEquals("a new start reads what was installed", origin, store().installedInfo.value["en-en"])
    }

    @Test
    fun aGzippedPackLoadsToo() = runBlocking {
        val gzipped = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(fixture("ja-en")) } }
        assertEquals("ja-en", store().load(ByteArrayInputStream(gzipped.toByteArray())))
    }

    @Test
    fun aFileThatIsntAPackIsRefusedAndNothingInstalled() = runBlocking {
        val store = store()
        assertThrows(IOException::class.java) {
            runBlocking { store.load(ByteArrayInputStream("not a dictionary".toByteArray())) }
        }
        assertEquals(emptySet<String>(), store.installed())
    }

    @Test
    fun anEntryIsFoundThroughTheInstalledPack() = runBlocking {
        val store = store()
        assertNull(store.find(request("get the hang of")))
        store.load(ByteArrayInputStream(fixture("en-en")))
        val result = store.find(request("get the hang of"))
        assertEquals("get the hang of", result?.hit?.matched)
        assertEquals(LookupLanguage.ENGLISH, result?.glosses)
        assertTrue(result?.attribution.orEmpty().isNotEmpty())
    }

    @Test
    fun irregularFormsComeFromThePacksOfThatLanguage() = runBlocking {
        val store = store()
        store.load(ByteArrayInputStream(fixture("en-en")))
        store.load(ByteArrayInputStream(fixture("ja-en")))
        assertEquals(listOf("get"), store.lemmas("Got", "en"))
        assertEquals("only English packs are asked", emptyList<String>(), store.lemmas("got", "ja"))
    }

    @Test
    fun aDeletedPackIsGoneAndForgotten() = runBlocking {
        val store = store()
        store.load(ByteArrayInputStream(fixture("en-en")))
        store.find(request("get"))
        store.delete("en-en")
        assertEquals(emptySet<String>(), store.installed())
        assertEquals(ModelState.Missing, store.states.value["en-en"])
        assertNull(store.find(request("get")))
        assertNull(store().installedInfo.value["en-en"])
    }
}
