package io.github.igarashitm.shadowcast.sync

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SyncPollTest {
    @Test
    fun aFileUnchangedSinceTheLastReadIsSkipped() {
        assertFalse(SyncPoll.changed(modified = 5_000, lastRead = 5_000))
        assertTrue(SyncPoll.changed(modified = 6_000, lastRead = 5_000))
        assertTrue("not read yet", SyncPoll.changed(modified = 5_000, lastRead = null))
    }

    @Test
    fun aStorageAppThatDoesNotSayWhenItChangedIsNotRead() {
        assertFalse(SyncPoll.changed(modified = null, lastRead = 5_000))
        assertFalse(SyncPoll.changed(modified = null, lastRead = null))
    }

    @Test
    fun checksEveryMinuteOnlyInTheForegroundAndStopsOnLeaving() = runTest {
        val foreground = MutableStateFlow(false)
        var checks = 0
        val job = launch { SyncPoll.whileForeground(foreground) { checks++ } }

        advanceTimeBy(5 * SyncPoll.INTERVAL_MS)
        runCurrent()
        assertEquals("not in the background", 0, checks)

        foreground.value = true
        runCurrent()
        advanceTimeBy(SyncPoll.INTERVAL_MS - 1)
        runCurrent()
        assertEquals(0, checks)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, checks)
        advanceTimeBy(2 * SyncPoll.INTERVAL_MS)
        runCurrent()
        assertEquals(3, checks)

        foreground.value = false
        runCurrent()
        advanceTimeBy(5 * SyncPoll.INTERVAL_MS)
        runCurrent()
        assertEquals("stopped on leaving", 3, checks)

        foreground.value = true
        runCurrent()
        advanceTimeBy(SyncPoll.INTERVAL_MS)
        runCurrent()
        assertEquals("back in the foreground", 4, checks)
        job.cancel()
    }
}
