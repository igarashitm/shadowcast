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
    fun oneDownloadShowsItsTitlePercentAndSize() {
        assertEquals("Downloading “Episode 506”", DownloadNotificationText.title(listOf(sized)))
        assertEquals("45% · 12.3 of 27.0 MB", DownloadNotificationText.text(listOf(sized)))
        assertEquals(45, DownloadNotificationText.percent(listOf(sized)))
        assertEquals("Cancel", DownloadNotificationText.cancelLabel(listOf(sized)))
    }

    @Test
    fun unknownSizeShowsBytesAndAnIndeterminateBar() {
        assertEquals("4.0 MB", DownloadNotificationText.text(listOf(unsized)))
        assertNull(DownloadNotificationText.percent(listOf(unsized)))
        assertNull(unsized.percent)
        assertNull(sized.copy(total = 0).percent)
    }

    @Test
    fun severalDownloadsShareOneNotification() {
        val both = listOf(sized, unsized)
        assertEquals("Downloading 2 episodes", DownloadNotificationText.title(both))
        assertEquals("Episode 506 45% · Bonus", DownloadNotificationText.text(both))
        assertNull(DownloadNotificationText.percent(both))
        assertEquals("Cancel all", DownloadNotificationText.cancelLabel(both))

        val second = ActiveDownload("c", "Next", downloaded = 3_000_000, total = 3_000_000)
        assertEquals(51, DownloadNotificationText.percent(listOf(sized, second)))
    }

    @Test
    fun beforeAnyProgressTheNotificationStillHasATitle() {
        assertEquals("Preparing downloads", DownloadNotificationText.title(emptyList()))
        assertEquals("", DownloadNotificationText.text(emptyList()))
        assertNull(DownloadNotificationText.percent(emptyList()))
    }

    @Test
    fun percentStaysInRange() {
        assertEquals(100, sized.copy(downloaded = 30_000_000).percent)
    }

    @Test
    fun failureSaysWhatToDoNext() {
        assertEquals("Couldn't download “Episode 506”", DownloadNotificationText.failureTitle("Episode 506"))
        assertEquals(
            "Not enough space. Open the episode in Shadowcast and tap Download to try again.",
            DownloadNotificationText.failureText("Not enough space."),
        )
        assertEquals(
            "Open the episode in Shadowcast and tap Download to try again.",
            DownloadNotificationText.failureText(" "),
        )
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
