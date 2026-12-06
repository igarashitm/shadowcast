package io.github.igarashitm.shadowcast.download

import io.github.igarashitm.shadowcast.data.db.DownloadState

/**
 * What a download attempt ([DownloadWorker]) leaves behind. A retryable failure (network, server
 * busy) is tried again with WorkManager's backoff, resuming the partial file, until [MAX_ATTEMPTS];
 * anything else fails and is shown. A download stopped by the system (constraints, the app killed)
 * goes back to the queue with its partial file, while one the user cancelled is left to the
 * cancel, which deletes it.
 */
object DownloadRules {
    const val MAX_ATTEMPTS = 6

    enum class AfterFailure { Retry, Fail }

    /** After attempt [attempt] (0 for the first) failed with [error]. */
    fun afterFailure(error: DownloadError, attempt: Int): AfterFailure =
        if (error.retryable && attempt + 1 < MAX_ATTEMPTS) AfterFailure.Retry else AfterFailure.Fail

    /** The state a stopped download goes back to; null when the user [cancelled] it. */
    fun afterStop(cancelled: Boolean): DownloadState? = if (cancelled) null else DownloadState.Queued

    /**
     * What follows a finished download: its transcripts are redone when the file differs from the
     * one they were made from ([previousKey], e.g. other inserted ads), and it joins Up Next when
     * new downloads do ([queueNewDownloads]) and it isn't [played].
     */
    data class Finish(val redoTranscripts: Boolean, val queue: Boolean)

    fun afterSuccess(previousKey: String?, key: String?, played: Boolean, queueNewDownloads: Boolean) = Finish(
        redoTranscripts = previousKey != null && key != null && previousKey != key,
        queue = queueNewDownloads && !played,
    )
}
