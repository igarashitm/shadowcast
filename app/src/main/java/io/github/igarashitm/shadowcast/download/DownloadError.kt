package io.github.igarashitm.shadowcast.download

import java.io.IOException

/**
 * Why a download failed (#64), shown on the episode and in the failure notification in the
 * device's language. [retryable] errors (network trouble, server errors) are worth retrying later;
 * the others need the user to do something.
 */
sealed class DownloadError(val retryable: Boolean) {
    data object CantConnect : DownloadError(retryable = true)

    data object StartOver : DownloadError(retryable = true)

    /** A server error or rate limit ([code] 5xx or 429). */
    data class ServerBusy(val code: Int) : DownloadError(retryable = true)

    /** Any other HTTP error [code]; the episode may have been removed. */
    data class Gone(val code: Int) : DownloadError(retryable = false)

    data class NoSpace(val neededBytes: Long, val keptFreeBytes: Long) : DownloadError(retryable = false)

    data object Interrupted : DownloadError(retryable = true)

    data object StoppedEarly : DownloadError(retryable = true)

    data object Empty : DownloadError(retryable = false)

    data object CantSave : DownloadError(retryable = false)

    /** Something no other reason covers; [type] is the exception's class name. */
    data class Unexpected(val type: String) : DownloadError(retryable = false)

    /**
     * The form kept in the database (the episode's download error), so it shows in the device's
     * current language. Rows written before #64 hold English text, which [decode] doesn't
     * recognize; the UI shows those as they are.
     */
    fun encode(): String = when (this) {
        is ServerBusy -> "$DOWNLOAD_PREFIX:$SERVER_BUSY:$code"
        is Gone -> "$DOWNLOAD_PREFIX:$GONE:$code"
        is NoSpace -> "$DOWNLOAD_PREFIX:$NO_SPACE:$neededBytes:$keptFreeBytes"
        is Unexpected -> "$DOWNLOAD_PREFIX:$UNEXPECTED:$type"
        else -> "$DOWNLOAD_PREFIX:${SIMPLE_DOWNLOAD_ERRORS.entries.first { it.value == this }.key}"
    }

    companion object {
        /** The error [encode] wrote, or null for anything else (such as English text from before #64). */
        fun decode(text: String): DownloadError? {
            val parts = text.split(':')
            if (parts.size < 2 || parts[0] != DOWNLOAD_PREFIX) return null
            val args = parts.drop(2)
            val numbers = args.mapNotNull { it.toLongOrNull() }.takeIf { it.size == args.size }.orEmpty()
            return when (parts[1]) {
                SERVER_BUSY -> numbers.singleOrNull()?.let { ServerBusy(it.toInt()) }
                GONE -> numbers.singleOrNull()?.let { Gone(it.toInt()) }
                NO_SPACE -> numbers.takeIf { it.size == 2 }?.let { NoSpace(it[0], it[1]) }
                UNEXPECTED -> args.singleOrNull()?.ifEmpty { null }?.let(::Unexpected)
                else -> SIMPLE_DOWNLOAD_ERRORS[parts[1]]?.takeIf { args.isEmpty() }
            }
        }
    }
}

private const val DOWNLOAD_PREFIX = "download"
private const val SERVER_BUSY = "server-busy"
private const val GONE = "gone"
private const val NO_SPACE = "no-space"
private const val UNEXPECTED = "unexpected"
private val SIMPLE_DOWNLOAD_ERRORS: Map<String, DownloadError> = mapOf(
    "cant-connect" to DownloadError.CantConnect,
    "start-over" to DownloadError.StartOver,
    "interrupted" to DownloadError.Interrupted,
    "stopped-early" to DownloadError.StoppedEarly,
    "empty" to DownloadError.Empty,
    "cant-save" to DownloadError.CantSave,
)

/** A download failed; the UI shows [reason], and [retryable] says whether to try again later. */
class DownloadException(val reason: DownloadError, cause: Throwable? = null) : IOException(reason.toString(), cause) {
    val retryable: Boolean get() = reason.retryable
}
