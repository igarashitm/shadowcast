package io.github.igarashitm.shadowcast.download

import io.github.igarashitm.shadowcast.data.db.DownloadState
import io.github.igarashitm.shadowcast.download.DownloadRules.AfterFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadRulesTest {
    @Test
    fun retryableFailuresAreTriedAgainUntilTheLastAttempt() {
        for (attempt in 0 until DownloadRules.MAX_ATTEMPTS - 1) {
            assertEquals(
                "attempt $attempt",
                AfterFailure.Retry,
                DownloadRules.afterFailure(DownloadError.CantConnect, attempt),
            )
        }
        assertEquals(
            AfterFailure.Fail,
            DownloadRules.afterFailure(
                DownloadError.CantConnect,
                DownloadRules.MAX_ATTEMPTS - 1,
            ),
        )
        assertEquals(AfterFailure.Retry, DownloadRules.afterFailure(DownloadError.ServerBusy(503), 0))
    }

    @Test
    fun permanentFailuresAreShownAtOnce() {
        assertEquals(AfterFailure.Fail, DownloadRules.afterFailure(DownloadError.Gone(404), 0))
        assertEquals(AfterFailure.Fail, DownloadRules.afterFailure(DownloadError.NoSpace(1, 2), 0))
        assertEquals(AfterFailure.Fail, DownloadRules.afterFailure(DownloadError.Empty, 0))
    }

    @Test
    fun aStoppedDownloadGoesBackToTheQueueUnlessTheUserCancelledIt() {
        assertEquals(DownloadState.Queued, DownloadRules.afterStop(cancelled = false))
        assertNull(DownloadRules.afterStop(cancelled = true))
    }

    @Test
    fun aDifferentFileRedoesItsTranscripts() {
        assertTrue(DownloadRules.afterSuccess("old", "new", played = false, queueNewDownloads = true).redoTranscripts)
        assertFalse("the same file", DownloadRules.afterSuccess("k", "k", false, true).redoTranscripts)
        assertFalse("first download", DownloadRules.afterSuccess(null, "k", false, true).redoTranscripts)
        assertFalse("unreadable now", DownloadRules.afterSuccess("k", null, false, true).redoTranscripts)
    }

    @Test
    fun onlyUnplayedDownloadsJoinUpNextWhenNewDownloadsDo() {
        assertTrue(DownloadRules.afterSuccess(null, "k", played = false, queueNewDownloads = true).queue)
        assertFalse(DownloadRules.afterSuccess(null, "k", played = true, queueNewDownloads = true).queue)
        assertFalse(DownloadRules.afterSuccess(null, "k", played = false, queueNewDownloads = false).queue)
    }
}
