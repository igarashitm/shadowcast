package io.github.igarashitm.shadowcast.dictionary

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
import io.github.igarashitm.shadowcast.container
import java.util.concurrent.TimeUnit

/**
 * Checks dictpack for newer dictionary packs about monthly, on unmetered networks only, and
 * updates the installed ones ([DictionaryStore.update]). Glue.
 */
class DictionaryUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as Application).container.dictionaries.update()
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "dictionary-update"
        private const val NOW = "dictionary-update-now"
        private const val DAYS = 30L

        /** Schedules the monthly check when [enabled], cancels it otherwise. */
        fun schedule(context: Context, enabled: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!enabled) {
                work.cancelUniqueWork(PERIODIC)
                return
            }
            val request = PeriodicWorkRequestBuilder<DictionaryUpdateWorker>(DAYS, TimeUnit.DAYS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(
                        NetworkType.UNMETERED,
                    ).setRequiresBatteryNotLow(true).build(),
                )
                .build()
            work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** Checks now, on any network: the user asked. */
        fun checkNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<DictionaryUpdateWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request)
        }
    }
}
