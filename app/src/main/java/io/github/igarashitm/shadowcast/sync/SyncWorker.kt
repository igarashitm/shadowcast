package io.github.igarashitm.shadowcast.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.igarashitm.shadowcast.ShadowcastApplication
import java.util.concurrent.TimeUnit

/**
 * Runs syncs through WorkManager (#70): every few hours while a sync file is chosen, so a device
 * left alone picks up the others' changes and leaves its own in the file, and once soon after a
 * request ([soon]), so a pause or a finished episode is written even when Android freezes or ends
 * the process right after, which an in-process delay didn't survive. It reads and writes through
 * the persisted document permission; the storage app moves the file, so no network constraint is
 * set here.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sync = (applicationContext as ShadowcastApplication).container.deviceSync
        sync.syncNow(inputData.getString(KEY_REASON) ?: "periodic")
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "device-sync"
        private const val SOON = "device-sync-soon"
        private const val KEY_REASON = "reason"
        private const val HOURS = 6L

        fun schedule(context: Context, enabled: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!enabled) {
                work.cancelUniqueWork(PERIODIC)
                work.cancelUniqueWork(SOON)
                return
            }
            val request = PeriodicWorkRequestBuilder<SyncWorker>(HOURS, TimeUnit.HOURS).build()
            work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** Syncs as [request] says, replacing a requested sync that hasn't run yet. */
        fun soon(context: Context, request: SyncRequest) {
            WorkManager.getInstance(context).enqueueUniqueWork(SOON, ExistingWorkPolicy.REPLACE, workFor(request))
        }

        /** The work for [request]: expedited when immediate (the app is in use then), else after its delay. */
        fun workFor(request: SyncRequest): OneTimeWorkRequest = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInputData(workDataOf(KEY_REASON to request.reason))
            .apply {
                if (request.immediate) {
                    setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                } else {
                    setInitialDelay(request.delayMs, TimeUnit.MILLISECONDS)
                }
            }
            .build()
    }
}
