package io.github.igarashitm.shadowcast.download

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.ui.Formats
import io.github.igarashitm.shadowcast.ui.toUiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The notifications of [DownloadWorker]: one shared, ongoing notification for every download in
 * progress (all workers post it under [PROGRESS_ID], so WorkManager's foreground service shows a
 * single entry), and one per episode for a download that failed for good.
 *
 * Without the notification permission (Android 13+) the foreground service still runs; the
 * system just doesn't show its notification, and failures aren't posted.
 */
object DownloadNotifications {
    private const val CHANNEL = "downloads"
    private const val PROGRESS_ID = 2_001

    /**
     * Foreground info for the current [active] downloads. The type is dataSync: WorkManager runs
     * workers in its own foreground service and supports no user-initiated data transfer jobs, and
     * automatic downloads start in the background, where such jobs can't be scheduled anyway. On
     * Android 15 dataSync is limited to 6 hours a day; when it runs out the worker is stopped and
     * rescheduled, and the partial file resumes like after any other interruption.
     */
    fun foregroundInfo(context: Context, active: List<ActiveDownload>): ForegroundInfo =
        ForegroundInfo(PROGRESS_ID, progress(context, active), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    private fun progress(context: Context, active: List<ActiveDownload>): Notification {
        ensureChannel(context)
        val percent = DownloadNotificationText.percent(active)
        val cancel = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, DownloadCancelReceiver::class.java)
                .putExtra(DownloadCancelReceiver.EXTRA_EPISODES, active.map { it.episodeId }.toTypedArray()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(title(context, active))
            .setContentText(text(context, active))
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openApp(context))
            .addAction(
                0,
                context.getString(
                    if (active.size >
                        1
                    ) {
                        R.string.library_download_cancel_all
                    } else {
                        R.string.common_cancel
                    },
                ),
                cancel,
            )
            .build()
    }

    private fun title(context: Context, active: List<ActiveDownload>): String = when (active.size) {
        0 -> context.getString(R.string.library_download_preparing)
        1 -> context.getString(R.string.library_download_one, active.single().title)
        else -> context.resources.getQuantityString(R.plurals.library_download_many, active.size, active.size)
    }

    /** One download: its percent and size; several: each title with its percent. */
    private fun text(context: Context, active: List<ActiveDownload>): String {
        val separator = context.getString(R.string.common_separator)
        return when (active.size) {
            0 -> ""

            1 -> active.single().let { d ->
                val size = d.total?.let {
                    context.getString(
                        R.string.library_download_size_of,
                        Formats.megabytes(d.downloaded, 1),
                        Formats.megabytes(it, 1),
                    )
                } ?: context.getString(R.string.common_megabytes, Formats.megabytes(d.downloaded, 1))
                d.percent?.let { context.getString(R.string.library_download_percent, it) + separator + size } ?: size
            }

            else -> active.joinToString(separator) { d ->
                d.percent?.let { context.getString(R.string.library_download_title_percent, d.title, it) } ?: d.title
            }
        }
    }

    /** Tells the user that [title] couldn't be downloaded, why ([reason], when known) and what to do next. */
    fun failed(context: Context, episodeId: String, title: String, reason: DownloadError?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(context)
        val hint = context.getString(R.string.library_download_failed_hint)
        val text = reason?.let {
            context.getString(R.string.library_download_failed_text, it.toUiText().resolve(context), hint)
        } ?: hint
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(context.getString(R.string.library_download_failed_title, title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(failureTag(episodeId), PROGRESS_ID, notification)
    }

    /** Removes a failure notice once the episode is downloaded again. */
    fun clearFailure(context: Context, episodeId: String) {
        NotificationManagerCompat.from(context).cancel(failureTag(episodeId), PROGRESS_ID)
    }

    private fun failureTag(episodeId: String) = "download-failed-$episodeId"

    private fun openApp(context: Context): PendingIntent? =
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }

    private fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.library_download_channel),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.library_download_channel_description)
            },
        )
    }
}

/** Cancel on the progress notification: cancels those downloads and removes their partial files. */
class DownloadCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ids = intent.getStringArrayExtra(EXTRA_EPISODES).orEmpty()
        val downloads = (context.applicationContext as Application).container.downloads
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                for (id in ids) downloads.cancel(id)
                DebugLog.i("Downloads", "Cancelled ${ids.size} download(s) from the notification")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_EPISODES = "episodes"
    }
}
