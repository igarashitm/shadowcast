package io.github.igarashitm.shadowcast.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LocalFilesTest {
    @Test
    fun episodeIdIsStableAndShort() {
        val uri = "content://com.android.providers.downloads/document/42"
        assertEquals(LocalFiles.episodeId(uri), LocalFiles.episodeId(uri))
        assertEquals(16, LocalFiles.episodeId(uri).length)
        assertNotEquals(LocalFiles.episodeId(uri), LocalFiles.episodeId("$uri/"))
        assertEquals("a9993e364706816a", LocalFiles.episodeId("abc"))
    }

    @Test
    fun titleDropsExtension() {
        assertEquals("6 Minute English", LocalFiles.title("6 Minute English.mp3", "document/42", "Untitled"))
        assertEquals("episode.final", LocalFiles.title("episode.final.m4a", null, "Untitled"))
        assertEquals("README", LocalFiles.title("README", null, "Untitled"))
    }

    @Test
    fun titleFallsBackToPathThenUntitled() {
        assertEquals("show", LocalFiles.title(null, "show.mp3", "Untitled"))
        assertEquals("Untitled", LocalFiles.title(null, null, "Untitled"))
        assertEquals("無題", LocalFiles.title(".mp3", null, "無題"))
    }
}
