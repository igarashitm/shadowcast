package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.db.EpisodeEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyLibraryTest {
    @Test
    fun importsOpenedFiles() {
        val json = """
            [
              {"id":"abc","uri":"content://x/1","title":"Ep 1","durationMs":60000,"positionMs":1500,
               "lastOpenedAt":42,"transcribedMs":30000,"transcriptComplete":false},
              {"id":"def","uri":"file:///a.mp3","title":"","transcriptComplete":true}
            ]
        """.trimIndent()

        val episodes = LegacyLibrary.parse(json, now = 100L)

        assertEquals(
            listOf(
                EpisodeEntity(
                    id = "abc",
                    title = "Ep 1",
                    localUri = "content://x/1",
                    durationMs = 60_000,
                    positionMs = 1_500,
                    lastOpenedAt = 42,
                    transcribedMs = 30_000,
                    addedAt = 100,
                ),
                EpisodeEntity(
                    id = "def",
                    title = "Untitled",
                    localUri = "file:///a.mp3",
                    lastOpenedAt = 100,
                    transcriptComplete = true,
                    addedAt = 100,
                ),
            ),
            episodes,
        )
    }

    @Test
    fun skipsBrokenEntries() {
        val episodes = LegacyLibrary.parse("""[{"id":"a"},{"uri":"x"},42,{"id":"b","uri":"u"}]""", now = 1L)

        assertEquals(listOf("b"), episodes.map { it.id })
    }

    @Test
    fun toleratesCorruptFiles() {
        assertTrue(LegacyLibrary.parse("{not json", now = 1L).isEmpty())
    }
}
