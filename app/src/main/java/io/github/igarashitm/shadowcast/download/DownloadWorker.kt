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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Downloads one episode. Retryable failures (network, server errors) return [Result.retry], so
 * WorkManager tries again with backoff and the partial file is resumed; after [MAX_ATTEMPTS] or a
 * permanent failure the episode shows the error.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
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
        var lastWrite = 0L
        return try {
            container.downloader.download(url, target, MIN_FREE_BYTES) { downloaded, total ->
                val now = System.currentTimeMillis()
                if (now - lastWrite >= PROGRESS_INTERVAL_MS) {
                    lastWrite = now
                    setProgress(workDataOf(KEY_DOWNLOADED to downloaded, KEY_TOTAL to (total ?: -1L)))
                    episodes.setDownload(id, DownloadState.Downloading, downloaded, null)
                }
            }
            val uri = EpisodeDownloads.fileUri(target)
            val durationMs = runCatching { AudioDecoder.durationMs(applicationContext, uri.toUri()) }.getOrDefault(0L)
            episodes.finishDownload(id, uri, durationMs)
            if (container.settings.current.queueNewDownloads && episode.playedAt == null) {
                val mode = episode.podcastId?.let { container.podcasts.queueMode(it) } ?: QueueMode.End
                container.episodes.addNewDownload(id, mode)
            }
            DebugLog.i("Downloads", "Downloaded \"${episode.title}\" (${target.length() / 1024} KiB, $durationMs ms)")
            Result.success()
        } catch (e: CancellationException) {
            if (stopReason != WorkInfo.STOP_REASON_CANCELLED_BY_APP) {
                withContext(NonCancellable) {
                    episodes.setDownload(id, DownloadState.Queued, AudioDownloader.partFile(target).length(), null)
                }
            }
            throw e
        } catch (e: DownloadException) {
            val bytes = AudioDownloader.partFile(target).length()
            if (e.retryable && runAttemptCount + 1 < MAX_ATTEMPTS) {
                DebugLog.w("Downloads", "\"${episode.title}\": ${e.message} (will retry)")
                episodes.setDownload(id, DownloadState.Queued, bytes, e.message)
                Result.retry()
            } else {
                DebugLog.w("Downloads", "\"${episode.title}\" failed: ${e.message}")
                episodes.setDownload(id, DownloadState.Failed, bytes, e.message)
                Result.failure()
            }
        } catch (e: Exception) {
            DebugLog.e("Downloads", "\"${episode.title}\" failed unexpectedly", e)
            episodes.setDownload(id, DownloadState.Failed, 0, "Download failed (${e.javaClass.simpleName}). Try again.")
            Result.failure()
        }
    }

    companion object {
        const val KEY_EPISODE = "episode"
        const val KEY_DOWNLOADED = "downloaded"
        const val KEY_TOTAL = "total"
        private const val MAX_ATTEMPTS = 6
        private const val PROGRESS_INTERVAL_MS = 1_000L

        /** Never fill the device: keep this much free after the download. */
        private const val MIN_FREE_BYTES = 200L * 1024 * 1024
    }
}
