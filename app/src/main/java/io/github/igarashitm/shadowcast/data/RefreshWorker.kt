package io.github.igarashitm.shadowcast.data

import android.app.Application
import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.settings.Settings
import java.util.concurrent.TimeUnit

/**
 * Background feed refresh. Runs periodically (inexact, battery-friendly WorkManager scheduling, no
 * exact alarms) and once at app start for feeds that are stale.
 */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as Application).container
        val staleAfterMs = inputData.getLong(KEY_STALE_AFTER_MS, -1).takeIf { it >= 0 }
        container.sync.refreshAll(staleAfterMs)
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "feed-refresh"
        private const val STARTUP = "feed-refresh-startup"
        private const val KEY_STALE_AFTER_MS = "staleAfterMs"

        /** (Re)schedules the periodic refresh for [settings]; keeps the existing timing if unchanged. */
        fun schedule(context: Context, settings: Settings) {
            val request = PeriodicWorkRequestBuilder<RefreshWorker>(settings.refreshHours.toLong(), TimeUnit.HOURS)
                .setConstraints(constraints(settings))
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        /** Refreshes feeds not updated within half the refresh interval, e.g. when the app opens. */
        fun refreshIfStale(context: Context, settings: Settings) {
            val request = OneTimeWorkRequestBuilder<RefreshWorker>()
                .setConstraints(constraints(settings))
                .setInputData(
                    workDataOf(KEY_STALE_AFTER_MS to TimeUnit.HOURS.toMillis(settings.refreshHours.toLong()) / 2),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(STARTUP, ExistingWorkPolicy.KEEP, request)
        }

        private fun constraints(settings: Settings) = Constraints.Builder()
            .setRequiredNetworkType(if (settings.refreshUnmeteredOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
    }
}
