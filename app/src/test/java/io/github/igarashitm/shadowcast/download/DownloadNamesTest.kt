package io.github.igarashitm.shadowcast.download

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadNamesTest {
    private val date = Instant.parse("2026-11-25T06:00:00Z").toEpochMilli()

    @Test
    fun namesFilesByDateAndTitle() {
        assertEquals(
            "2026-11-25 Idioms at work.mp3",
            DownloadNames.file("Idioms at work", date, "https://cdn/ep42.mp3?x=1", "audio/mpeg"),
        )
        assertEquals("Trailer.m4a", DownloadNames.file("Trailer", null, "https://cdn/play", "audio/x-m4a"))
    }

    @Test
    fun removesCharactersFileSystemsReject() {
        assertEquals(
            "2026-11-25 Q&A What is it Part 1 2.mp3",
            DownloadNames.file("Q&A: What is it? Part 1/2", date, "https://cdn/a.mp3", null),
        )
        assertEquals("Linda Sam", DownloadNames.folder("Linda / Sam\u0000"))
        assertEquals("Podcast", DownloadNames.folder("..."))
    }

    @Test
    fun limitsLength() {
        val name = DownloadNames.file("x".repeat(500), date, "https://cdn/a.mp3", null)
        assertEquals("2026-11-25 ".length + 120 + ".mp3".length, name.length)
    }

    @Test
    fun picksExtension() {
        assertEquals("mp3", DownloadNames.extension("https://dts.podtrac.com/redirect.mp3/host/file.mp3?aid=1", null))
        assertEquals("m4a", DownloadNames.extension("https://cdn/file", "audio/mp4; codecs=mp4a"))
        assertEquals("ogg", DownloadNames.extension("https://cdn/file.OGG", null))
        assertEquals("mp3", DownloadNames.extension("https://cdn/file.php?id=3", "application/octet-stream"))
    }
}
