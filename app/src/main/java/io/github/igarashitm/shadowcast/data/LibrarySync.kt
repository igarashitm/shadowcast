package io.github.igarashitm.shadowcast.data

import androidx.core.net.toFile
import androidx.core.net.toUri
import io.github.igarashitm.shadowcast.data.db.ShadowcastDatabase
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.download.AutoDownloadPlanner
import io.github.igarashitm.shadowcast.download.EpisodeDownloads
import io.github.igarashitm.shadowcast.settings.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Keeps subscriptions current: refreshes feeds (one failing feed never stops the others), then
 * applies automatic downloads and removes played downloads according to [AppSettings].
 * Used by the periodic background refresh and by pull-to-refresh.
 */
class LibrarySync(
    private val db: ShadowcastDatabase,
    private val podcasts: PodcastRepository,
    private val downloads: EpisodeDownloads,
    private val settings: AppSettings,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    data class Summary(val refreshed: Int, val failed: Int, val newEpisodes: Int)

    private val lock = Mutex()

    /** Refreshes all podcasts, or only those not refreshed within [staleAfterMs]. */
    suspend fun refreshAll(staleAfterMs: Long? = null): Summary = lock.withLock {
        var refreshed = 0
        var failed = 0
        var added = 0
        val now = clock()
        for (podcast in db.podcasts().listAll()) {
            if (staleAfterMs != null && podcast.lastRefreshedAt?.let { now - it < staleAfterMs } == true) continue
            try {
                added += podcasts.refresh(podcast.id)
                refreshed++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
                DebugLog.w("Sync", "Refresh failed for \"${podcast.title}\": ${e.message}")
            }
        }
        DebugLog.i("Sync", "Refreshed $refreshed podcasts ($failed failed), $added new episodes")
        applyAutoDownloadsLocked()
        Summary(refreshed, failed, added)
    }

    suspend fun applyAutoDownloads() = lock.withLock { applyAutoDownloadsLocked() }

    private suspend fun applyAutoDownloadsLocked() {
        val current = settings.current
        val rules = db.podcasts().listAll().map {
            AutoDownloadPlanner.PodcastRule(it.id, it.autoDownload, it.keepLatest)
        }
        val episodes = db.episodes().listPodcastEpisodes()
        val plan = withContext(Dispatchers.IO) {
            AutoDownloadPlanner.plan(
                rules = rules,
                episodes = episodes,
                downloadedBytes = { e ->
                    e.localUri?.toUri()?.takeIf { it.scheme == "file" }?.toFile()?.length() ?: e.audioBytes ?: 0L
                },
                storageLimitBytes = current.storageLimitGb?.let { it * GB },
                deletePlayedAfterMs = current.deletePlayedAfterDays?.let { it * DAY_MS },
                now = clock(),
            )
        }
        for (id in plan.delete) downloads.delete(id)
        for (id in plan.download) downloads.download(id, unmeteredOnly = current.downloadUnmeteredOnly)
        if (plan.download.isNotEmpty() || plan.delete.isNotEmpty() || plan.skippedForSpace > 0) {
            DebugLog.i(
                "Sync",
                "Auto-download: ${plan.download.size} queued, ${plan.delete.size} played removed, " +
                    "${plan.skippedForSpace} skipped for the storage limit",
            )
        }
    }

    private companion object {
        const val GB = 1024L * 1024 * 1024
        const val DAY_MS = 86_400_000L
    }
}
