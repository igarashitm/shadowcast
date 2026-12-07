package io.github.igarashitm.shadowcast.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The work a sync request becomes: survives the process, waits its delay, carries its reason. */
class SyncWorkerTest {
    @Test
    fun aPauseWaitsItsDelayInWorkManager() {
        val spec = SyncWorker.workFor(SyncRequest("paused", 5_000)).workSpec
        assertEquals(5_000L, spec.initialDelay)
        assertFalse(spec.expedited)
        assertEquals("paused", spec.input.getString("reason"))
    }

    @Test
    fun anImmediateRequestIsExpedited() {
        val spec = SyncWorker.workFor(SyncRequest("app in the foreground", 0)).workSpec
        assertEquals(0L, spec.initialDelay)
        assertTrue(spec.expedited)
    }
}
