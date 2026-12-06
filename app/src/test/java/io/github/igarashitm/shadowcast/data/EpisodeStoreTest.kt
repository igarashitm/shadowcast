package io.github.igarashitm.shadowcast.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.data.db.EpisodeEntity
import io.github.igarashitm.shadowcast.data.db.PodcastEntity
import io.github.igarashitm.shadowcast.data.db.ShadowcastDatabase
import io.github.igarashitm.shadowcast.speaker.EpisodeSpeakers
import io.github.igarashitm.shadowcast.transcript.TranscriptParagraph
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The library's episodes through the store: Recent's order, what removing an episode from Recent
 * keeps (a podcast episode stays in its podcast, played, without its progress; an opened file is
 * forgotten), and the per-episode files kept beside the transcript.
 */
@RunWith(AndroidJUnit4::class)
class EpisodeStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, ShadowcastDatabase::class.java).build()
    private val store = EpisodeStore(context, db)

    @After
    fun close() = db.close()

    private fun phrase(i: Int) = TranscriptSegment(
        i,
        i * 1_000L,
        i * 1_000L + 900,
        listOf(
            TranscriptWord(
                i,
                "w$i",
                i * 1_000L,
                i,
            ),
        ),
    )

    private suspend fun podcast(): Long = db.podcasts().insert(
        PodcastEntity(
            feedUrl = "https://example.com/feed",
            title = "Small Talk",
            author = null,
            description = null,
            link = null,
            artworkUrl = null,
            etag = null,
            lastModified = null,
            subscribedAt = 1L,
            lastRefreshedAt = null,
        ),
    )

    private suspend fun episode(id: String, podcastId: Long? = null, lastOpenedAt: Long? = null) = db.episodes().upsert(
        EpisodeEntity(
            id = id,
            title = "Episode $id",
            addedAt = 1L,
            podcastId = podcastId,
            localUri = "file:///episodes/$id.mp3",
            lastOpenedAt = lastOpenedAt,
            positionMs = 30_000,
            transcribedMs = 60_000,
            transcriptComplete = true,
            playedAt = 5L,
        ),
    )

    @Test
    fun recentListsOpenedEpisodesNewestFirst() = runTest {
        episode("a", lastOpenedAt = 10L)
        episode("b", lastOpenedAt = 20L)
        episode("never")
        assertEquals(listOf("b", "a"), store.list().map { it.id })
        store.markOpened("a")
        assertEquals(listOf("a", "b"), store.list().map { it.id })
        assertEquals("a", store.lastOpened()?.id)
        assertNull(store.markOpened("missing"))
    }

    @Test
    fun removingAPodcastEpisodeKeepsItInThePodcastPlayedButWithoutProgress() = runTest {
        val podcast = podcast()
        episode("e", podcastId = podcast, lastOpenedAt = 10L)
        store.appendSegment("e", phrase(0))
        store.delete("e")
        val kept = store.get("e")
        assertEquals(0L, kept?.positionMs)
        assertNull("off Recent", kept?.lastOpenedAt)
        assertEquals(0L, kept?.transcribedMs)
        assertEquals(5L, kept?.playedAt)
        assertEquals(podcast, kept?.podcastId)
        assertTrue(store.loadTranscript("e").isEmpty())
        assertEquals(emptyList<Episode>(), store.list())
    }

    @Test
    fun removingAnOpenedFileForgetsIt() = runTest {
        episode("f", lastOpenedAt = 10L)
        store.appendSegment("f", phrase(0))
        store.delete("f")
        assertNull(store.get("f"))
        assertTrue(store.loadTranscript("f").isEmpty())
    }

    @Test
    fun speakerNamesAndStateAreKeptPerEpisodeUntilDeleted() = runTest {
        val names = EpisodeSpeakers().named("A", "Mina")
        store.saveSpeakerNames("e", names)
        store.saveSpeakerState("e", "{\"next\":2}")
        assertEquals(names, store.loadSpeakerNames("e"))
        assertEquals(EpisodeSpeakers(), store.loadSpeakerNames("other"))
        store.deleteSpeakerState("e")
        assertEquals(EpisodeSpeakers(), store.loadSpeakerNames("e"))
        assertNull(store.loadSpeakerState("e"))
    }

    @Test
    fun anUntimedTranscriptIsSavedAsParagraphs() = runTest {
        val paragraphs =
            listOf(TranscriptParagraph("Host", "Welcome back."), TranscriptParagraph(null, "Today, idioms."))
        assertNull(store.loadTextTranscript("e"))
        store.saveTextTranscript("e", paragraphs)
        assertEquals(paragraphs, store.loadTextTranscript("e"))
    }
}
