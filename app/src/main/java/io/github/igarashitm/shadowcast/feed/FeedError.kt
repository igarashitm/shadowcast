package io.github.igarashitm.shadowcast.feed

import java.io.IOException

/**
 * Why a feed or subscription list couldn't be used (#64). The UI turns it into text in the
 * device's language; the exception message stays a short English description for the debug log.
 */
sealed interface FeedError {
    data class Unreachable(val host: String) : FeedError

    /** The server answered with an HTTP error [code]; the UI picks the hint from the code. */
    data class HttpStatus(val code: Int) : FeedError

    data object TooLarge : FeedError

    data object Interrupted : FeedError

    data object NotAFeed : FeedError

    data object NotOpml : FeedError

    data object NotAnAddress : FeedError

    data object NoFeed : FeedError

    data object FileUnreadable : FeedError

    /**
     * The form kept in the database (a podcast's last refresh error), so the page can show it in
     * whatever language the device uses later. Rows written before #64 hold English text, which
     * [decode] doesn't recognize; the UI shows those as they are.
     */
    fun encode(): String = when (this) {
        is Unreachable -> "$FEED_PREFIX:$UNREACHABLE:$host"
        is HttpStatus -> "$FEED_PREFIX:$HTTP:$code"
        else -> "$FEED_PREFIX:${SIMPLE_FEED_ERRORS.entries.first { it.value == this }.key}"
    }

    companion object {
        /** The error [encode] wrote, or null for anything else (such as English text from before #64). */
        fun decode(text: String): FeedError? {
            val parts = text.split(':', limit = 3)
            if (parts.size < 2 || parts[0] != FEED_PREFIX) return null
            val arg = parts.getOrNull(2)
            return when (parts[1]) {
                UNREACHABLE -> arg?.ifEmpty { null }?.let(::Unreachable)
                HTTP -> arg?.toIntOrNull()?.let(::HttpStatus)
                else -> SIMPLE_FEED_ERRORS[parts[1]]?.takeIf { arg == null }
            }
        }
    }
}

private const val FEED_PREFIX = "feed"
private const val UNREACHABLE = "unreachable"
private const val HTTP = "http"
private val SIMPLE_FEED_ERRORS: Map<String, FeedError> = mapOf(
    "too-large" to FeedError.TooLarge,
    "interrupted" to FeedError.Interrupted,
    "not-a-feed" to FeedError.NotAFeed,
    "not-opml" to FeedError.NotOpml,
    "not-an-address" to FeedError.NotAnAddress,
    "no-feed" to FeedError.NoFeed,
    "file-unreadable" to FeedError.FileUnreadable,
)

/** The response wasn't a podcast feed, or couldn't be fetched or read. The UI shows [reason]. */
class FeedException(val reason: FeedError, cause: Throwable? = null) : IOException(reason.toString(), cause)
