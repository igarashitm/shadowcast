package io.github.igarashitm.shadowcast.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.data.EpisodeStore
import io.github.igarashitm.shadowcast.data.PodcastRepository
import io.github.igarashitm.shadowcast.data.db.ShadowcastDatabase
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.download.EpisodeDownloads
import io.github.igarashitm.shadowcast.feed.FeedFetcher
import io.github.igarashitm.shadowcast.playback.NowPlaying
import io.github.igarashitm.shadowcast.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Losing access to the sync file (9d1b336): without the persisted permission (after a reinstall,
 * say) a sync stops with LostAccess, logs it once and doesn't try again, even after a restart,
 * until the file is chosen again; without a file nothing happens at all.
 */
@RunWith(AndroidJUnit4::class)
class DeviceSyncTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, ShadowcastDatabase::class.java).build()
    private val settings = AppSettings(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val scheduled = mutableListOf<SyncRequest>()

    private fun sync(): DeviceSync {
        val episodes = EpisodeStore(context, db)
        val podcasts = PodcastRepository(db, FeedFetcher(), episodes, EpisodeDownloads(context, db))
        return DeviceSync(context, db, podcasts, episodes, settings, NowPlaying(), scope) { scheduled += it }
    }

    @Before
    fun clearLog() = DebugLog.clear()

    @After
    fun close() {
        scope.cancel()
        db.close()
    }

    private fun lostAccessLines() = DebugLog.lines.value.count { "Lost access to the sync file" in it }

    @Test
    fun withoutASyncFileNothingHappens() = runBlocking {
        val sync = sync()
        assertFalse(sync.syncNow("test"))
        assertNull(sync.status.value.lastError)
    }

    @Test
    fun aFileWithoutPermissionIsLostAccessLoggedOnceAndNotRetried() = runBlocking {
        settings.update { it.copy(syncFile = "content://com.example.storage/document/sync.json") }
        val sync = sync()
        assertFalse(sync.syncNow("test"))
        assertEquals(SyncError.LostAccess, sync.status.value.lastError)
        assertFalse(sync.status.value.running)
        assertFalse(sync.syncNow("again"))
        assertEquals("logged once", 1, lostAccessLines())
        val restarted = sync()
        assertEquals("remembered across a restart", SyncError.LostAccess, restarted.status.value.lastError)
        assertFalse(restarted.syncNow("after restart"))
        assertEquals(1, lostAccessLines())
    }

    @Test
    fun aRequestGoesToWorkManagerOnlyWithASyncFile() {
        val sync = sync()
        sync.request(SyncRequest("paused", 5_000))
        assertEquals(emptyList<SyncRequest>(), scheduled)
        settings.update { it.copy(syncFile = "content://com.example.storage/document/sync.json") }
        sync.request(SyncRequest("paused", 5_000))
        sync.request("app in the foreground")
        assertEquals(listOf(SyncRequest("paused", 5_000), SyncRequest("app in the foreground", 0)), scheduled)
    }
}
