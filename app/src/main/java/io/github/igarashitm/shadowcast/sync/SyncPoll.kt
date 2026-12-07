package io.github.igarashitm.shadowcast.sync

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * While the app is in the foreground, the sync file is checked every [INTERVAL_MS] (#70), so an
 * open app picks up what another device did without waiting for the next pause or the 6-hour
 * worker. A check only asks the storage app when the file last changed, and reads and merges
 * only when that changed since the last read ([changed]). Nothing polls in the background.
 */
object SyncPoll {
    const val INTERVAL_MS = 60_000L

    /**
     * Whether the file changed since the last read: its last change [modified] differs from the
     * one [lastRead] saw. A storage app that doesn't report it (null) is never read this way.
     */
    fun changed(modified: Long?, lastRead: Long?): Boolean = modified != null && modified != lastRead

    /** Runs [check] every [intervalMs] while [foreground] is true; leaving the foreground stops it at once. */
    suspend fun whileForeground(foreground: Flow<Boolean>, intervalMs: Long = INTERVAL_MS, check: suspend () -> Unit) {
        foreground.distinctUntilChanged().collectLatest { shown ->
            if (!shown) return@collectLatest
            while (true) {
                delay(intervalMs)
                check()
            }
        }
    }
}
