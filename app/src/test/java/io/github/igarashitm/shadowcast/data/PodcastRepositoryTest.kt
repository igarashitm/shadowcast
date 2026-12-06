package io.github.igarashitm.shadowcast.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.data.db.ShadowcastDatabase
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.download.EpisodeDownloads
import io.github.igarashitm.shadowcast.feed.FeedError
import io.github.igarashitm.shadowcast.feed.FeedException
import io.github.igarashitm.shadowcast.feed.FeedFetcher
import io.github.igarashitm.shadowcast.net.Cleartext
import io.github.igarashitm.shadowcast.net.Http
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Subscribing and refreshing through the repository, against a local feed server and an in-memory
 * database: one podcast per feed, a moved feed followed, refresh results recorded, and private feed
 * addresses (which can carry the listener's token, d0f58ac) kept out of the debug log.
 */
@RunWith(AndroidJUnit4::class)
class PodcastRepositoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, ShadowcastDatabase::class.java).build()
    private val server = MockWebServer()
    private var now = 1_000L
    private val repository = PodcastRepository(
        db,
        FeedFetcher(Http.client(upgrade = { it })),
        EpisodeStore(context, db),
        EpisodeDownloads(context, db),
        clock = { now },
    )
    private val permitted = Cleartext.permitted

    private fun feed(vararg items: String) = MockResponse(
        200,
        headersOf("ETag", "\"v${items.size}\""),
        "<rss version=\"2.0\"><channel><title>Small Talk</title>" +
            items.joinToString("") { "<item><guid>$it</guid><title>Episode $it</title></item>" } +
            "</channel></rss>",
    )

    private fun url(path: String) = server.url(path).toString()

    @Before
    fun start() {
        Cleartext.permitted = { true }
        server.start()
        DebugLog.clear()
    }

    @After
    fun stop() {
        server.close()
        db.close()
        Cleartext.permitted = permitted
    }

    @Test
    fun subscribingTwiceKeepsOnePodcastAndFetchesOnce() = runBlocking {
        server.enqueue(feed("1", "2"))
        val id = repository.subscribe(url("/feed"))
        assertEquals(id, repository.subscribe(url("/feed")))
        assertEquals(1, server.requestCount)
        assertEquals(2, db.episodes().listForPodcast(id).size)
        assertTrue(repository.isSubscribed(url("/feed")))
    }

    @Test
    fun aMovedFeedIsSavedUnderItsNewAddress() = runBlocking {
        server.enqueue(MockResponse(301, headersOf("Location", url("/new"))))
        server.enqueue(feed("1"))
        val id = repository.subscribe(url("/old"))
        assertEquals(url("/new"), db.podcasts().get(id)?.feedUrl)
        assertEquals(id, repository.subscribedId(url("/old"), movedTo = url("/new")))
    }

    @Test
    fun aPrivateFeedsAddressIsLoggedAsItsHostOnly() = runBlocking {
        server.enqueue(feed("1"))
        repository.subscribe(url("/feed/u123?auth=secret"))
        val log = DebugLog.text()
        assertTrue(log, log.contains("Subscribed to \"Small Talk\" (${server.hostName})"))
        assertFalse(log, log.contains("secret"))
        assertFalse(log, log.contains("u123"))
    }

    @Test
    fun aRefreshAddsNewEpisodesAndANotModifiedFeedNone() = runBlocking {
        server.enqueue(feed("1"))
        val id = repository.subscribe(url("/feed"))
        server.enqueue(feed("1", "2", "3"))
        now = 2_000L
        assertEquals(2, repository.refresh(id))
        server.enqueue(MockResponse(304, headersOf()))
        now = 3_000L
        assertEquals(0, repository.refresh(id))
        assertEquals(3_000L, db.podcasts().get(id)?.lastRefreshedAt)
        assertEquals(
            "\"v3\"",
            server.let {
                it.takeRequest()
                it.takeRequest()
                it.takeRequest()
            }.headers["If-None-Match"],
        )
    }

    @Test
    fun aFailedRefreshIsRecordedOnThePodcastAndRethrown() = runBlocking {
        server.enqueue(feed("1"))
        val id = repository.subscribe(url("/feed"))
        server.enqueue(MockResponse(404, headersOf()))
        val error = assertThrows(FeedException::class.java) { runBlocking { repository.refresh(id) } }
        assertEquals(FeedError.HttpStatus(404), error.reason)
        assertNotNull(db.podcasts().get(id)?.lastRefreshError)
        server.enqueue(feed("1"))
        repository.refresh(id)
        assertEquals("cleared by the next success", null, db.podcasts().get(id)?.lastRefreshError)
    }
}
