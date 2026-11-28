package io.github.igarashitm.shadowcast.download

import android.content.Context
import android.net.Uri
import androidx.core.net.toFile
import androidx.core.net.toUri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import io.github.igarashitm.shadowcast.data.db.DownloadState
import io.github.igarashitm.shadowcast.data.db.EpisodeEntity
import io.github.igarashitm.shadowcast.data.db.ShadowcastDatabase
import io.github.igarashitm.shadowcast.debug.DebugLog
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Starts, cancels and deletes episode downloads. Each download is a unique WorkManager job, so it
 * survives the app going to the background or being killed, waits for a network, and retries with
 * backoff; [DownloadWorker] resumes partial files with Range requests.
 *
 * Files go to `Android/media/<package>/<podcast>/`, visible to file managers without any storage
 * permission (and removed with the app).
 */
class EpisodeDownloads(private val context: Context, private val db: ShadowcastDatabase) {
    private val episodes = db.episodes()
    private val workManager get() = WorkManager.getInstance(context)

    /** Queues a download; [unmeteredOnly] waits for Wi-Fi (automatic downloads), otherwise any network. */
    suspend fun download(episodeId: String, unmeteredOnly: Boolean = false) {
        val episode = episodes.get(episodeId) ?: return
        if (episode.localUri != null || episode.audioUrl == null) return
        episodes.setDownload(episodeId, DownloadState.Queued, episode.downloadedBytes, null)
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_EPISODE to episodeId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (unmeteredOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        workManager.enqueueUniqueWork(workName(episodeId), ExistingWorkPolicy.KEEP, request)
        DebugLog.i("Downloads", "Queued \"${episode.title}\" (unmeteredOnly=$unmeteredOnly)")
    }

    /** Cancels [episodeId]'s download job only, for an episode whose row is already gone. */
    fun cancelWork(episodeId: String) {
        workManager.cancelUniqueWork(workName(episodeId))
    }

    /** Stops a download and throws away what was downloaded so far. */
    suspend fun cancel(episodeId: String) {
        workManager.cancelUniqueWork(workName(episodeId))
        val episode = episodes.get(episodeId) ?: return
        withContext(Dispatchers.IO) { targetFile(episode)?.let { AudioDownloader.partFile(it).delete() } }
        if (episode.localUri == null) episodes.clearDownload(episodeId)
    }

    /** Deletes a downloaded file; played state and position are kept. */
    suspend fun delete(episodeId: String) {
        cancel(episodeId)
        val episode = episodes.get(episodeId) ?: return
        val file = episode.localUri?.toUri()?.takeIf { it.scheme == "file" }?.toFile()
        if (episode.podcastId == null) return
        withContext(Dispatchers.IO) { file?.delete() }
        episodes.clearDownload(episodeId)
        DebugLog.i("Downloads", "Deleted download of \"${episode.title}\"")
    }

    /** Where an episode's download goes; null for episodes that aren't from a podcast feed. */
    suspend fun targetFile(episode: EpisodeEntity): File? {
        val podcastId = episode.podcastId ?: return null
        val url = episode.audioUrl ?: return null
        val podcast = db.podcasts().get(podcastId) ?: return null
        val root = context.externalMediaDirs.firstOrNull { it != null } ?: File(context.filesDir, "downloads")
        return File(
            File(root, DownloadNames.folder(podcast.title)),
            DownloadNames.file(episode.title, episode.publishedAt, url, episode.audioType),
        )
    }

    companion object {
        const val TAG = "episode-download"

        fun workName(episodeId: String) = "download-$episodeId"

        fun fileUri(file: File): String = Uri.fromFile(file).toString()
    }
}
