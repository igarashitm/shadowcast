package io.github.igarashitm.shadowcast.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadProgressTest {
    private val sized = ActiveDownload("a", "Episode 506", downloaded = 12_300_000, total = 27_000_000)
    private val unsized = ActiveDownload("b", "Bonus", downloaded = 4_000_000, total = null)

    @Test
    fun oneDownloadShowsItsPercent() {
        assertEquals(45, DownloadNotificationText.percent(listOf(sized)))
        assertEquals(45, sized.percent)
    }

    @Test
    fun unknownSizeShowsAnIndeterminateBar() {
        assertNull(DownloadNotificationText.percent(listOf(unsized)))
        assertNull(unsized.percent)
        assertNull(sized.copy(total = 0).percent)
    }

    @Test
    fun severalDownloadsShareOneNotification() {
        val both = listOf(sized, unsized)
        assertNull(DownloadNotificationText.percent(both))

        val second = ActiveDownload("c", "Next", downloaded = 3_000_000, total = 3_000_000)
        assertEquals(51, DownloadNotificationText.percent(listOf(sized, second)))
    }

    @Test
    fun beforeAnyProgressTheBarIsIndeterminate() {
        assertNull(DownloadNotificationText.percent(emptyList()))
    }

    @Test
    fun percentStaysInRange() {
        assertEquals(100, sized.copy(downloaded = 30_000_000).percent)
    }

    @Test
    fun activeDownloadsKeepStartOrderAndForgetFinishedOnes() {
        val active = ActiveDownloads()
        active.update(sized)
        active.update(unsized)
        assertEquals(listOf("a", "b"), active.update(sized.copy(downloaded = 20_000_000)).map { it.episodeId })
        assertEquals(20_000_000, active.all().first().downloaded)
        assertEquals(listOf("b"), active.remove("a").map { it.episodeId })
        assertEquals(emptyList<ActiveDownload>(), active.remove("b"))
    }

    @Test
    fun notificationPermissionIsAskedOnceFromAndroid13() {
        assertTrue(NotificationPermission.shouldAsk(sdk = 33, granted = false, askedBefore = false))
        assertFalse(NotificationPermission.shouldAsk(sdk = 32, granted = false, askedBefore = false))
        assertFalse(NotificationPermission.shouldAsk(sdk = 34, granted = true, askedBefore = false))
        assertFalse(NotificationPermission.shouldAsk(sdk = 34, granted = false, askedBefore = true))
    }
}
