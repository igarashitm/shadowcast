package io.github.igarashitm.shadowcast.download

import android.app.Application
import android.content.Context
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.igarashitm.shadowcast.audio.AudioDecoder
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.data.QueueMode
import io.github.igarashitm.shadowcast.data.db.DownloadState
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.transcript.AudioFileKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Downloads one episode. Retryable failures (network, server errors) return [Result.retry], so
 * WorkManager tries again with backoff and the partial file is resumed; after
 * [DownloadRules.MAX_ATTEMPTS] or a permanent failure the episode shows the error, and a
 * notification says so ([DownloadRules] decides what each attempt leaves behind).
 *
 * While it runs, the worker is foreground work with the shared progress notification
 * ([DownloadNotifications]), so Android doesn't pause a long download in the background. Android
 * 12+ refuses to start a foreground service from the background, which is where automatic
 * downloads usually start; those carry on as ordinary background work, which the system may stop
 * and reschedule, and the download resumes from the partial file.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private var foreground = true

    override suspend fun doWork(): Result {
        val container = (applicationContext as Application).container
        val episodes = container.database.episodes()
        val id = inputData.getString(KEY_EPISODE) ?: return Result.failure()
        val episode = episodes.get(id) ?: return Result.failure()
        if (episode.localUri != null) return Result.success()
        val url = episode.audioUrl ?: return Result.failure()
        val target = container.downloads.targetFile(episode) ?: return Result.failure()

        DebugLog.i("Downloads", "Downloading \"${episode.title}\" (attempt ${runAttemptCount + 1}) to ${target.path}")
        episodes.setDownload(id, DownloadState.Downloading, episode.downloadedBytes, null)
        DownloadNotifications.clearFailure(applicationContext, id)
        val active = container.activeDownloads
        showProgress(active.update(ActiveDownload(id, episode.title, episode.downloadedBytes, null)))
        var lastWrite = 0L
        return try {
            container.downloader.download(url, target, MIN_FREE_BYTES) { downloaded, total ->
                val now = System.currentTimeMillis()
                if (now - lastWrite >= PROGRESS_INTERVAL_MS) {
                    lastWrite = now
                    setProgress(workDataOf(KEY_DOWNLOADED to downloaded, KEY_TOTAL to (total ?: -1L)))
                    episodes.setDownload(id, DownloadState.Downloading, downloaded, null)
                    showProgress(active.update(ActiveDownload(id, episode.title, downloaded, total)))
                }
            }
            if (episodes.get(id) == null) {
                target.delete()
                DebugLog.i("Downloads", "\"${episode.title}\" finished after its podcast was removed; file deleted")
                return Result.success()
            }
            val uri = EpisodeDownloads.fileUri(target)
            val durationMs = runCatching { AudioDecoder.durationMs(applicationContext, uri.toUri()) }.getOrDefault(0L)
            val key = AudioFileKey.of(applicationContext, uri.toUri())
            episodes.finishDownload(id, uri, durationMs, key)
            val finish = DownloadRules.afterSuccess(
                episode.audioKey,
                key,
                played = episode.playedAt != null,
                queueNewDownloads = container.settings.current.queueNewDownloads,
            )
            if (finish.redoTranscripts) {
                DebugLog.i(
                    "Downloads",
                    "\"${episode.title}\" is a different file than before (other ads?); transcripts timed by it are redone",
                )
                container.episodes.resetDeviceTranscript(id)
            }
            if (finish.queue) {
                val mode = episode.podcastId?.let { container.podcasts.queueMode(it) } ?: QueueMode.End
                container.episodes.addNewDownload(id, mode)
            }
            DebugLog.i("Downloads", "Downloaded \"${episode.title}\" (${target.length() / 1024} KiB, $durationMs ms)")
            Result.success()
        } catch (e: CancellationException) {
            DownloadRules.afterStop(cancelled = stopReason == WorkInfo.STOP_REASON_CANCELLED_BY_APP)?.let { state ->
                withContext(NonCancellable) {
                    episodes.setDownload(id, state, AudioDownloader.partFile(target).length(), null)
                }
            }
            throw e
        } catch (e: DownloadException) {
            val bytes = AudioDownloader.partFile(target).length()
            if (DownloadRules.afterFailure(e.reason, runAttemptCount) == DownloadRules.AfterFailure.Retry) {
                DebugLog.w("Downloads", "\"${episode.title}\": ${e.message} (will retry)")
                episodes.setDownload(id, DownloadState.Queued, bytes, e.reason.encode())
                Result.retry()
            } else {
                DebugLog.w("Downloads", "\"${episode.title}\" failed: ${e.message}")
                episodes.setDownload(id, DownloadState.Failed, bytes, e.reason.encode())
                DownloadNotifications.failed(applicationContext, id, episode.title, e.reason)
                Result.failure()
            }
        } catch (e: Exception) {
            DebugLog.e("Downloads", "\"${episode.title}\" failed unexpectedly", e)
            val reason = DownloadError.Unexpected(e.javaClass.simpleName)
            episodes.setDownload(id, DownloadState.Failed, 0, reason.encode())
            DownloadNotifications.failed(applicationContext, id, episode.title, null)
            Result.failure()
        } finally {
            active.remove(id)
        }
    }

    /** Shows [active] in the progress notification; see the class description for when that's refused. */
    private suspend fun showProgress(active: List<ActiveDownload>) {
        if (!foreground) return
        try {
            setForeground(DownloadNotifications.foregroundInfo(applicationContext, active))
        } catch (e: IllegalStateException) {
            foreground = false
            DebugLog.i("Downloads", "Continuing without a progress notification: ${e.message}")
        }
    }

    companion object {
        const val KEY_EPISODE = "episode"
        const val KEY_DOWNLOADED = "downloaded"
        const val KEY_TOTAL = "total"
        private const val PROGRESS_INTERVAL_MS = 1_000L

        /** Never fill the device: keep this much free after the download. */
        private const val MIN_FREE_BYTES = 200L * 1024 * 1024
    }
}
