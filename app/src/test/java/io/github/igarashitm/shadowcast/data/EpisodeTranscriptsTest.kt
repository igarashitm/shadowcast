package io.github.igarashitm.shadowcast.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.data.db.EpisodeEntity
import io.github.igarashitm.shadowcast.data.db.ShadowcastDatabase
import io.github.igarashitm.shadowcast.transcript.PublisherTranscript
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptSource
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** An episode's saved transcripts and translations, kept apart by source, through the store. */
@RunWith(AndroidJUnit4::class)
class EpisodeTranscriptsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, ShadowcastDatabase::class.java).build()
    private val store = EpisodeStore(context, db)

    @After
    fun close() = db.close()

    private fun phrase(i: Int, text: String) =
        TranscriptSegment(i, i * 1_000L, i * 1_000L + 900, listOf(TranscriptWord(i, text, i * 1_000L, i)))

    private suspend fun episode(entity: EpisodeEntity = EpisodeEntity(id = "e", title = "Episode", addedAt = 1L)) =
        db.episodes().upsert(entity)

    @Test
    fun eachSourceKeepsItsOwnTranscriptAndTranslations() = runTest {
        episode()
        store.appendSegment("e", phrase(0, "device"))
        store.appendSegment("e", phrase(1, "more"))
        store.replaceTranscript("e", listOf(phrase(0, "publisher")), TranscriptSource.PUBLISHER)
        store.appendTranslation("e", "ja", 0, "デバイス")
        store.appendTranslation("e", "ja", 0, "出版社", TranscriptSource.PUBLISHER)

        assertEquals(listOf("device", "more"), store.loadTranscript("e").map { it.words.single().text })
        assertEquals(
            listOf("publisher"),
            store.loadTranscript("e", TranscriptSource.PUBLISHER).map {
                it.words.single().text
            },
        )
        assertEquals(mapOf(0 to "デバイス"), store.loadTranslations("e", "ja"))
        assertEquals(mapOf(0 to "出版社"), store.loadTranslations("e", "ja", TranscriptSource.PUBLISHER))
    }

    @Test
    fun transcribingAgainResetsOnlyTheDeviceTranscript() = runTest {
        episode(
            EpisodeEntity(
                id = "e",
                title = "Episode",
                addedAt = 1L,
                transcribedMs = 60_000,
                transcriptComplete = true,
                transcriptEngine = "Parakeet",
                publisherEngine = "Publisher (WebVTT)",
                alignment = "{\"key\":\"k\"}",
            ),
        )
        store.appendSegment("e", phrase(0, "device"))
        store.appendTranslation("e", "ja", 0, "デバイス")
        store.replaceTranscript("e", listOf(phrase(0, "publisher")), TranscriptSource.PUBLISHER)

        store.resetDeviceTranscript("e")

        assertTrue(store.loadTranscript("e").isEmpty())
        assertTrue(store.loadTranslations("e", "ja").isEmpty())
        assertEquals(1, store.loadTranscript("e", TranscriptSource.PUBLISHER).size)
        val episode = requireNotNull(store.get("e"))
        assertEquals(0L, episode.transcribedMs)
        assertFalse(episode.transcriptComplete)
        assertNull(episode.transcriptEngine)
        assertEquals("the publisher's sync stays", "{\"key\":\"k\"}", episode.alignment)
    }

    @Test
    fun aPublisherTranscriptTimedByTheDeviceIsRedoneWithIt() = runTest {
        episode(
            EpisodeEntity(
                id = "e",
                title = "Episode",
                addedAt = 1L,
                publisherEngine = PublisherTranscript.TIMED_ON_DEVICE,
                alignment = "{\"key\":\"k\"}",
            ),
        )
        store.resetDeviceTranscript("e")
        val episode = requireNotNull(store.get("e"))
        assertNull(episode.publisherEngine)
        assertNull(episode.alignment)
    }

    @Test
    fun deletingTheTranscriptRemovesEverySource() = runTest {
        episode()
        store.appendSegment("e", phrase(0, "device"))
        store.replaceTranscript("e", listOf(phrase(0, "publisher")), TranscriptSource.PUBLISHER)
        store.appendTranslation("e", "ja", 0, "出版社", TranscriptSource.PUBLISHER)

        store.deleteTranscript("e")

        assertTrue(store.loadTranscript("e").isEmpty())
        assertTrue(store.loadTranscript("e", TranscriptSource.PUBLISHER).isEmpty())
        assertTrue(store.loadTranslations("e", "ja", TranscriptSource.PUBLISHER).isEmpty())
    }

    @Test
    fun aPublisherTranscriptSavedInTheDeviceSlotMovesToItsOwnOnce() = runTest {
        episode(
            EpisodeEntity(
                id = "e",
                title = "Episode",
                addedAt = 1L,
                transcribedMs = 30_000,
                transcriptComplete = true,
                transcriptEngine = "Publisher (WebVTT)",
            ),
        )
        store.appendSegment("e", phrase(0, "publisher"))
        store.appendTranslation("e", "ja", 0, "出版社")

        val episode = requireNotNull(store.get("e"))

        assertEquals("Publisher (WebVTT)", episode.publisherEngine)
        assertNull(episode.transcriptEngine)
        assertFalse(episode.transcriptComplete)
        assertTrue(store.loadTranscript("e").isEmpty())
        assertEquals(1, store.loadTranscript("e", TranscriptSource.PUBLISHER).size)
        assertEquals(mapOf(0 to "出版社"), store.loadTranslations("e", "ja", TranscriptSource.PUBLISHER))
    }
}
