package io.github.igarashitm.shadowcast.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadErrorTest {
    @Test
    fun everyErrorSurvivesTheDatabase() {
        val errors = listOf(
            DownloadError.CantConnect,
            DownloadError.StartOver,
            DownloadError.ServerBusy(503),
            DownloadError.Gone(404),
            DownloadError.NoSpace(120_000_000, 200_000_000),
            DownloadError.Interrupted,
            DownloadError.StoppedEarly,
            DownloadError.Empty,
            DownloadError.CantSave,
            DownloadError.Unexpected("IllegalStateException"),
        )
        for (error in errors) assertEquals(error, DownloadError.decode(error.encode()))
    }

    @Test
    fun englishTextFromBeforeIsNotAnError() {
        assertNull(DownloadError.decode("The podcast's server answered 404; the episode may have been removed."))
        assertNull(DownloadError.decode("download"))
        assertNull(DownloadError.decode("download:gone"))
        assertNull(DownloadError.decode("download:no-space:1"))
        assertNull(DownloadError.decode("download:server-busy:x"))
        assertNull(DownloadError.decode("download:unexpected:"))
        assertNull(DownloadError.decode("download:empty:1"))
        assertNull(DownloadError.decode("download:something-new"))
    }

    @Test
    fun retryableFollowsTheReason() {
        assertTrue(DownloadException(DownloadError.ServerBusy(503)).retryable)
        assertFalse(DownloadException(DownloadError.Gone(404)).retryable)
        assertEquals("Gone(code=404)", DownloadException(DownloadError.Gone(404)).message)
    }
}
