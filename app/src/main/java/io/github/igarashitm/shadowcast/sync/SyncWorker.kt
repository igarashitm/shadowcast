package io.github.igarashitm.shadowcast.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.igarashitm.shadowcast.ShadowcastApplication
import java.util.concurrent.TimeUnit

/**
 * Syncs every few hours while a sync file is chosen (#70), so a device left alone picks up the
 * others' changes and leaves its own in the file. It reads and writes through the persisted
 * document permission; the storage app moves the file, so no network constraint is set here.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sync = (applicationContext as ShadowcastApplication).container.deviceSync
        sync.syncNow("periodic")
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "device-sync"
        private const val HOURS = 6L

        fun schedule(context: Context, enabled: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!enabled) {
                work.cancelUniqueWork(PERIODIC)
                return
            }
            val request = PeriodicWorkRequestBuilder<SyncWorker>(HOURS, TimeUnit.HOURS).build()
            work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
