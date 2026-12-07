package io.github.igarashitm.shadowcast.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.data.db.EpisodeEntity
import io.github.igarashitm.shadowcast.data.db.ShadowcastDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Up Next (#78) through the store and its SQL, on an in-memory database. */
@RunWith(AndroidJUnit4::class)
class UpNextTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, ShadowcastDatabase::class.java).build()
    private val store = EpisodeStore(context, db)

    @After
    fun close() = db.close()

    private suspend fun episode(
        id: String,
        downloaded: Boolean = true,
        playedAt: Long? = null,
        positionMs: Long = 0,
        publishedAt: Long? = null,
    ) = db.episodes().upsert(
        EpisodeEntity(
            id = id,
            title = "Episode $id",
            addedAt = 1L,
            localUri = if (downloaded) "file:///episodes/$id.mp3" else null,
            playedAt = playedAt,
            positionMs = positionMs,
            publishedAt = publishedAt,
        ),
    )

    private suspend fun upNext() = store.observeQueue().first().map { it.id }

    @Test
    fun queuingAddsToTheEndOnce() = runTest {
        for (id in listOf("a", "b")) episode(id)
        store.enqueue("a")
        store.enqueue("b")
        store.enqueue("a")

        assertEquals(listOf("a", "b"), upNext())
    }

    @Test
    fun playingAnEpisodePutsItOnTop() = runTest {
        for (id in listOf("a", "b", "c")) episode(id)
        for (id in listOf("a", "b")) store.enqueue(id)

        store.playNow("b")
        assertEquals("a queued episode moves up", listOf("b", "a"), upNext())

        store.playNow("c")
        assertEquals("an unqueued one joins on top", listOf("c", "b", "a"), upNext())
    }

    @Test
    fun replayingAPlayedEpisodeDoesntQueueIt() = runTest {
        episode("a")
        episode("old", playedAt = 5L)
        store.enqueue("a")

        store.playNow("old")

        assertEquals(listOf("a"), upNext())
    }

    @Test
    fun finishingAnEpisodeTakesItOffUpNextAndKeepsTheFirstPlayedTime() = runTest {
        for (id in listOf("a", "b")) episode(id)
        for (id in listOf("a", "b")) store.enqueue(id)

        store.markPlayedIfNot("a")
        val first = store.get("a")?.playedAt
        store.markPlayedIfNot("a")

        assertEquals(listOf("b"), upNext())
        assertNotNull(first)
        assertEquals("finishing again doesn't move the played time", first, store.get("a")?.playedAt)
    }

    @Test
    fun markingPlayedByHandStartsOverAndLeavesUpNextButUnplayedStaysQueued() = runTest {
        for (id in listOf("a", "b")) episode(id, positionMs = 60_000)
        for (id in listOf("a", "b")) store.enqueue(id)

        store.setPlayed("a", played = true)
        store.setPlayed("b", played = false)

        assertEquals(listOf("b"), upNext())
        assertEquals(0L, store.get("a")?.positionMs)
        assertEquals(0L, store.get("b")?.positionMs)
        assertNull(store.get("b")?.playedAt)
    }

    @Test
    fun theNextEpisodeIsTheFirstDownloadedOneAfterTheFinishedOne() = runTest {
        episode("now")
        episode("streamed", downloaded = false)
        episode("next")
        for (id in listOf("now", "streamed", "next")) store.enqueue(id)

        assertEquals("the streamed one is skipped", "next", store.nextInQueue("now")?.id)

        store.markPlayedIfNot("now")
        store.markPlayedIfNot("next")
        assertNull("nothing downloaded is left", store.nextInQueue("next"))
    }

    @Test
    fun anotherDevicesOrderReplacesUpNextAndUnknownEpisodesAreLeftOut() = runTest {
        for (id in listOf("a", "b", "c")) episode(id)
        for (id in listOf("a", "b", "c")) store.enqueue(id)

        store.replaceQueue(listOf("c", "elsewhere", "a"))

        assertEquals(listOf("c", "a"), upNext())
    }

    @Test
    fun aPlayedMarkFromAnotherDeviceKeepsItsPositionAndLeavesUpNext() = runTest {
        episode("a", positionMs = 10_000)
        store.enqueue("a")

        store.applySynced("a", played = true, positionMs = 42_000)

        assertEquals(emptyList<String>(), upNext())
        assertNotNull(store.get("a")?.playedAt)
        assertEquals(42_000L, store.get("a")?.positionMs)
    }

    @Test
    fun aRecentTimeFromAnotherDeviceOrdersRecentAndARemovalLeavesIt() = runTest {
        for (id in listOf("a", "b")) episode(id, positionMs = 5_000)

        store.applySyncedOpened("a", 2_000)
        store.applySyncedOpened("b", 3_000)
        assertEquals(listOf("b", "a"), store.list().map { it.id })

        store.applySyncedOpened("b", null)
        assertEquals(listOf("a"), store.list().map { it.id })
        assertEquals("only Recent changes", 5_000L, store.get("b")?.positionMs)
    }

    @Test
    fun aNewDownloadJoinsUpNextAsItsPodcastSays() = runTest {
        for (id in listOf("top", "later", "front", "end", "off")) episode(id)
        for (id in listOf("top", "later")) store.enqueue(id)

        store.addNewDownload("front", QueueMode.Front)
        assertEquals("behind the one being listened to", listOf("top", "front", "later"), upNext())

        store.addNewDownload("end", QueueMode.End)
        assertEquals(listOf("top", "front", "later", "end"), upNext())

        store.addNewDownload("off", QueueMode.Off)
        assertEquals(listOf("top", "front", "later", "end"), upNext())
    }

    @Test
    fun movingPlayingNextAndLastReorderUpNext() = runTest {
        for (id in listOf("a", "b", "c", "d")) {
            episode(id)
            store.enqueue(id)
        }
        store.moveInQueue("d", 0)
        assertEquals(listOf("d", "a", "b", "c"), upNext())
        store.playNext("c", currentId = "d")
        assertEquals(listOf("d", "c", "a", "b"), upNext())
        store.playLast("d")
        assertEquals(listOf("c", "a", "b", "d"), upNext())
    }
}
