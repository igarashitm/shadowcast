package io.github.igarashitm.shadowcast.sync

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.edit
import androidx.core.net.toUri
import io.github.igarashitm.shadowcast.data.EpisodeSort
import io.github.igarashitm.shadowcast.data.EpisodeStore
import io.github.igarashitm.shadowcast.data.PodcastRepository
import io.github.igarashitm.shadowcast.data.SyncedPosition
import io.github.igarashitm.shadowcast.data.db.ShadowcastDatabase
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.feed.FeedUrls
import io.github.igarashitm.shadowcast.playback.NowPlaying
import io.github.igarashitm.shadowcast.settings.AppSettings
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Why the last sync failed, for Settings to explain. */
enum class SyncError {
    /** The app can no longer open the file (permission revoked, or the storage app removed). */
    LostAccess,

    /** The file was deleted or moved away. */
    FileGone,

    /** The file isn't a sync file, or a newer app version wrote it. */
    NotASyncFile,

    /** Anything else; the debug log has the details. */
    Failed,
}

/** What Settings and the Debug screen show about sync. */
data class SyncStatus(
    val fileName: String? = null,
    val running: Boolean = false,
    val lastSyncAt: Long? = null,
    val lastError: SyncError? = null,
    /** Each device's section as the last read saw it, newest first, and when that read was. */
    val lastRead: List<SectionSeen> = emptyList(),
    val lastReadAt: Long? = null,
)

/**
 * Syncs subscriptions, played marks, positions and Up Next through the sync file the user picked
 * (#70, experimental): read every device's section, merge ([SyncMerge]), apply to the database,
 * write this device's section back ([SharedFileStorage]). The app makes no network request for
 * it; the storage app (usually Drive) moves the file. Nothing happens while no file is chosen.
 *
 * Between syncs it keeps the last merge and the library as it was right after, which is how
 * [SyncMerge.stamp] tells this device's own changes from ones it received.
 */
class DeviceSync(
    private val context: Context,
    private val database: ShadowcastDatabase,
    private val podcasts: PodcastRepository,
    private val episodes: EpisodeStore,
    private val settings: AppSettings,
    private val nowPlaying: NowPlaying,
    private val scope: CoroutineScope,
    private val schedule: (SyncRequest) -> Unit = { SyncWorker.soon(context, it) },
) {
    private val prefs = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val dir = File(context.filesDir, "sync")
    private val mergedFile = File(dir, "merged.json")
    private val lastFile = File(dir, "last.json")
    private val seenFile = File(dir, "seen.json")
    private val mutex = Mutex()

    @Volatile
    private var runningSince: Pair<String, Long>? = null

    private val _status = MutableStateFlow(
        SyncStatus(
            lastSyncAt = prefs.getLong(KEY_LAST_SYNC, 0).takeIf { it > 0 },
            lastError = prefs.getString(KEY_LAST_ERROR, null)?.let { name ->
                SyncError.entries.firstOrNull {
                    it.name ==
                        name
                }
            },
        ),
    )
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    private val deviceId: String
        get() = prefs.getString(KEY_DEVICE, null) ?: UUID.randomUUID().toString().replace("-", "").take(16)
            .also { prefs.edit { putString(KEY_DEVICE, it) } }

    private val label: String get() = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    init {
        settings.current.syncFile.ifEmpty { null }?.let { uri ->
            scope.launch(Dispatchers.IO) { _status.update { it.copy(fileName = displayName(uri)) } }
        }
    }

    /**
     * Syncs after [delayMs] through WorkManager ([SyncWorker.soon]), replacing a sync requested
     * earlier that hasn't started, so it runs even if the process is frozen or ended meanwhile;
     * does nothing without a sync file. Several requests in a row (pauses, foreground) make one sync.
     */
    fun request(reason: String, delayMs: Long = 0) = request(SyncRequest(reason, delayMs))

    fun request(request: SyncRequest) {
        if (settings.current.syncFile.isEmpty()) return
        schedule(request)
    }

    /** Uses the document at [uri] (read and write permission already taken) and syncs with it. */
    fun useFile(uri: String) {
        if (settings.current.syncFile != uri) forget()
        settings.update { it.copy(syncFile = uri) }
        SyncWorker.schedule(context, enabled = true)
        prefs.edit { remove(KEY_LAST_ERROR) }
        _status.update { it.copy(lastError = null) }
        scope.launch(Dispatchers.IO) { _status.update { it.copy(fileName = displayName(uri)) } }
        DebugLog.i(TAG, "Sync file chosen")
        request("sync file chosen")
    }

    /** Stops syncing; the file stays where it is, and the app gives up its access to it. */
    fun stop() {
        val uri = settings.current.syncFile.ifEmpty { null } ?: return
        settings.update { it.copy(syncFile = "") }
        SyncWorker.schedule(context, enabled = false)
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                uri.toUri(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        forget()
        prefs.edit {
            remove(KEY_LAST_SYNC)
            remove(KEY_LAST_ERROR)
        }
        _status.value = SyncStatus()
        DebugLog.i(TAG, "Sync stopped")
    }

    /**
     * Syncs now, after any sync already running. Returns whether it succeeded. Once access to the
     * file is lost (its permission is gone, e.g. after a reinstall, or the storage app refuses it),
     * it doesn't try again, and logs it once, until the file is chosen again ([useFile]): Settings
     * and the library say so, with Choose again.
     */
    suspend fun syncNow(reason: String): Boolean {
        runningSince?.let { (running, since) ->
            DebugLog.i(
                TAG,
                "Sync ($reason) waits for the one started ${(System.currentTimeMillis() - since) / 1000} s ago ($running)",
            )
        }
        return mutex.withLock {
            runningSince = reason to System.currentTimeMillis()
            try {
                syncLocked(reason)
            } finally {
                runningSince = null
            }
        }
    }

    private suspend fun syncLocked(reason: String): Boolean {
        val uri = settings.current.syncFile.ifEmpty { null } ?: return false
        if (_status.value.lastError == SyncError.LostAccess) return false
        val granted = hasPersistedAccess(uri)
        _status.update { it.copy(running = true) }
        val error = try {
            if (!granted) throw SecurityException("no persisted read and write permission for the sync file")
            withContext(NonCancellable + Dispatchers.IO) { sync(uri, reason) }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            val why = if (granted) "the storage app refused it" else "its permission is gone"
            DebugLog.w(TAG, "Lost access to the sync file ($why); not syncing until it's chosen again", e)
            SyncError.LostAccess
        } catch (e: FileNotFoundException) {
            DebugLog.w(TAG, "The sync file is gone", e)
            SyncError.FileGone
        } catch (e: SyncFormatException) {
            DebugLog.w(TAG, "Not a sync file: ${e.message}")
            SyncError.NotASyncFile
        } catch (e: Exception) {
            DebugLog.e(TAG, "Sync failed", e)
            SyncError.Failed
        }
        val now = System.currentTimeMillis()
        prefs.edit {
            if (error == null) putLong(KEY_LAST_SYNC, now)
            if (error == null) remove(KEY_LAST_ERROR) else putString(KEY_LAST_ERROR, error.name)
        }
        _status.update {
            it.copy(running = false, lastError = error, lastSyncAt = if (error == null) now else it.lastSyncAt)
        }
        return error == null
    }

    /** Forgets what this device knows of the sync file, for a new file or none. */
    private fun forget() {
        mergedFile.delete()
        lastFile.delete()
        seenFile.delete()
        readModified = null
    }

    private suspend fun sync(uri: String, reason: String) {
        val device = deviceId
        val seenBefore = seenFile.takeIf { it.exists() }?.readText()?.let(SyncFormat::decodeShared).orEmpty()
        val storage = SharedFileStorage(device, load = { read(uri) }, save = { write(uri, it) }, seenBefore)
        val started = System.currentTimeMillis()
        val freshness = freshness(uri, started)
        val sections = storage.read()
        val seen = SectionSeen.of(sections, started)
        _status.update { it.copy(lastRead = seen, lastReadAt = started) }
        DebugLog.i(
            TAG,
            "Read the sync file ($reason; $freshness): " +
                seen.joinToString("; ") { it.describe() }.ifEmpty { "no devices yet" },
        )
        for ((old, kept) in storage.olderInFile) {
            DebugLog.w(
                TAG,
                "The storage app served an old copy of ${old.label.ifEmpty { "?" }} (${old.device.take(4)}): " +
                    "#${old.writes}, ${SectionSeen.age(
                        started - old.writtenAt,
                    )} old; keeping #${kept.writes} seen before",
            )
        }
        val stored = sections.firstOrNull { it.device == device }
        val previous = mergedFile.takeIf { it.exists() }?.readText()?.let(SyncFormat::decode)
        val last = lastFile.takeIf { it.exists() }?.readText()?.let(SyncFormat::decodeLocal)
        val local = snapshot()
        val own = SyncMerge.stamp(previous, last, local, device, started)
        var merged = SyncMerge.merge(listOf(own) + sections.filter { it.device != device }, device, started)
            .copy(label = label)

        val subscriptions = SyncMerge.plan(merged, local, playingKey(local))
        merged = applySubscriptions(subscriptions, merged)
        val afterSubscribing = if (subscriptions.subscribe.isEmpty()) local else snapshot()
        val plan = SyncMerge.plan(merged, afterSubscribing, playingKey(afterSubscribing))
        apply(plan)

        val write = SyncMerge.needsWrite(merged, stored, started)
        val writes = (previous?.writes ?: 0) + if (write) 1 else 0
        merged = merged.copy(writes = writes)
        dir.mkdirs()
        mergedFile.writeText(SyncFormat.encode(merged))
        lastFile.writeText(SyncFormat.encodeLocal(snapshot()))
        if (write) {
            storage.write(merged)
            readModified = lastModified(uri)
        }
        seenFile.writeText(SyncFormat.encodeShared(storage.seen))
        val applied = "applied ${subscriptions.subscribe.size} subscribed, ${subscriptions.unsubscribe.size} " +
            "unsubscribed, ${plan.podcasts.size} podcast settings, ${plan.episodes.size} episodes" +
            if (plan.upNext != null) ", Up Next order" else ""
        DebugLog.i(
            TAG,
            if (write) {
                "Wrote section #$writes (${merged.podcasts.size} podcasts, ${merged.episodes.size} episodes); $applied"
            } else {
                "Nothing new to write (section #$writes as stored); $applied"
            },
        )
    }

    /**
     * Asks the storage app to refresh the file ([android.content.ContentResolver.refresh], which a
     * provider may ignore) and says what it reports as the file's last change, for the debug log:
     * whether a read can be told to be fresh, and whether the content it gives is older than that.
     * Keeps that change as the one this read saw, for [poll].
     */
    private fun freshness(uri: String, now: Long): String {
        val refreshed = runCatching { context.contentResolver.refresh(uri.toUri(), null, null) }.getOrDefault(false)
        val modified = lastModified(uri)
        readModified = modified
        return "refresh ${if (refreshed) "done" else "not supported"}, last changed " +
            (modified?.let { SectionSeen.age((now - it).coerceAtLeast(0)) + " ago" } ?: "unknown")
    }

    /** When the storage app says the file last changed, or null if it doesn't say. */
    private fun lastModified(uri: String): Long? = runCatching {
        context.contentResolver.query(
            uri.toUri(),
            arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
            null,
            null,
            null,
        )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
    }.getOrNull()

    /** The file's last change as of this device's last read or write, so [poll] skips a file nobody touched. */
    @Volatile
    private var readModified: Long? = null

    private var unknownChangeLogged = false

    /** Checks the sync file every minute while [foreground] is true ([SyncPoll]). */
    suspend fun pollWhile(foreground: Flow<Boolean>) = SyncPoll.whileForeground(foreground) { poll() }

    /** Syncs when the file changed since the last read; without a sync file, or with access lost, does nothing. */
    private suspend fun poll() {
        val uri = settings.current.syncFile.ifEmpty { null } ?: return
        if (_status.value.lastError == SyncError.LostAccess) return
        val modified = withContext(Dispatchers.IO) { lastModified(uri) }
        if (modified == null && !unknownChangeLogged) {
            unknownChangeLogged = true
            DebugLog.i(TAG, "The storage app doesn't say when the sync file changed; not checking it while open")
        }
        if (SyncPoll.changed(modified, readModified)) syncNow("sync file changed")
    }

    /** The library as sync sees it ([SyncSnapshot]); keeps the episode ids for applying the plan. */
    private suspend fun snapshot(): LocalState {
        val snapshot = SyncSnapshot.of(
            database.podcasts().listAll(),
            database.episodes().listPodcastEpisodes(),
            database.episodes().queueIds(),
        )
        latest = snapshot
        return snapshot.local
    }

    /** The latest [snapshot], whose episode ids the plan is applied to. */
    private var latest = SyncSnapshot(LocalState(), emptyMap())

    /** The episode playing here, whose position a sync leaves alone; a paused one follows ([SyncMerge.plan]). */
    private fun playingKey(local: LocalState): EpisodeKey? = latest.keyOf(nowPlaying.loadedId.value)
        ?.takeIf { nowPlaying.isPlaying.value && it in local.episodes }

    /** Subscribes and unsubscribes as [plan] says; a feed now at another address is marked moved in [merged]. */
    private suspend fun applySubscriptions(plan: SyncPlan, merged: SyncFile): SyncFile {
        var result = merged
        for (url in plan.subscribe) {
            try {
                val id = podcasts.subscribe(url)
                val now = database.podcasts().get(id)?.feedUrl
                if (now != null && now != url) {
                    result = result.copy(
                        podcasts = result.podcasts + (url to result.podcasts.getValue(url).copy(movedTo = now)),
                    )
                }
                DebugLog.i(TAG, "Subscribed to ${FeedUrls.forLog(url)} from another device")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w(
                    TAG,
                    "Couldn't subscribe to ${FeedUrls.forLog(url)} from another device; trying again next sync",
                    e,
                )
            }
        }
        for (url in plan.unsubscribe) {
            val id = database.podcasts().findByFeedUrl(url)?.id ?: continue
            podcasts.unsubscribe(id)
            DebugLog.i(TAG, "Unsubscribed from ${FeedUrls.forLog(url)} on another device")
        }
        return result
    }

    private suspend fun apply(plan: SyncPlan) {
        for (change in plan.podcasts) {
            val id = database.podcasts().findByFeedUrl(change.feedUrl)?.id ?: continue
            change.sort?.let { name ->
                EpisodeSort.entries.firstOrNull { it.name == name }?.let { podcasts.setEpisodeSort(id, it) }
            }
            change.autoDownload?.let { podcasts.setAutoDownload(id, it.enabled, it.keepLatest) }
            change.language?.let { podcasts.setLanguage(id, it.value) }
        }
        for (change in plan.episodes) {
            val id = latest.ids[change.key] ?: continue
            if (change.played != null || change.positionMs != null) {
                episodes.applySynced(id, change.played, change.positionMs)
            }
            if (change.positionMs != null && id == nowPlaying.loadedId.value) {
                nowPlaying.syncedPosition.tryEmit(SyncedPosition(id, change.positionMs))
            }
            change.opened?.let { episodes.applySyncedOpened(id, it.value) }
        }
        plan.upNext?.let { order -> episodes.replaceQueue(order.mapNotNull(latest.ids::get)) }
    }

    /** Whether the app still holds the read and write permission it took when the file was chosen. */
    private fun hasPersistedAccess(uri: String): Boolean = runCatching {
        context.contentResolver.persistedUriPermissions.any {
            it.uri.toString() == uri && it.isReadPermission && it.isWritePermission
        }
    }.getOrDefault(false)

    private fun read(uri: String): String = context.contentResolver.openInputStream(uri.toUri())?.use { input ->
        input.bufferedReader().readText()
    } ?: throw FileNotFoundException("The sync file can't be opened")

    private fun write(uri: String, text: String) {
        val output = context.contentResolver.openOutputStream(uri.toUri(), "wt")
            ?: throw FileNotFoundException("The sync file can't be written")
        output.use { it.write(text.toByteArray()) }
    }

    private fun displayName(uri: String): String? = runCatching {
        context.contentResolver.query(uri.toUri(), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    private companion object {
        const val TAG = "Sync"
        const val KEY_DEVICE = "deviceId"
        const val KEY_LAST_SYNC = "lastSyncAt"
        const val KEY_LAST_ERROR = "lastError"
    }
}
