package io.github.igarashitm.shadowcast.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.data.RetranscriptionStatus
import io.github.igarashitm.shadowcast.download.DownloadError
import io.github.igarashitm.shadowcast.feed.FeedError
import io.github.igarashitm.shadowcast.feed.SearchError

/**
 * The words for the typed reasons of the library's plain-Kotlin packages (#64): feeds, search,
 * downloads and the re-transcription queue. Errors kept in the database ([storedFeedError],
 * [storedDownloadError]) are decoded here too; rows from before #64 hold English text and are
 * shown as they are.
 */
fun FeedError.toUiText(): UiText = when (this) {
    is FeedError.Unreachable -> UiText.of(R.string.library_feed_unreachable, host)

    is FeedError.HttpStatus -> UiText.of(
        when (code) {
            401, 403 -> R.string.library_feed_http_refused
            404, 410 -> R.string.library_feed_http_not_found
            in 500..599 -> R.string.library_feed_http_server
            else -> R.string.library_feed_http_other
        },
        code,
    )

    FeedError.TooLarge -> UiText.of(R.string.library_feed_too_large)

    FeedError.Interrupted -> UiText.of(R.string.library_feed_interrupted)

    FeedError.NotAFeed -> UiText.of(R.string.library_feed_not_a_feed)

    FeedError.NotOpml -> UiText.of(R.string.library_feed_not_opml)

    FeedError.NotAnAddress -> UiText.of(R.string.library_feed_not_an_address)

    FeedError.NoFeed -> UiText.of(R.string.library_feed_no_feed)

    FeedError.FileUnreadable -> UiText.of(R.string.library_file_unopenable)
}

fun SearchError.toUiText(): UiText = when (this) {
    is SearchError.DirectoryStatus -> if (code == 403 || code == 429) {
        UiText.of(R.string.library_search_rate_limited)
    } else {
        UiText.of(R.string.library_search_status, code)
    }

    SearchError.Unreachable -> UiText.of(R.string.library_search_unreachable)

    SearchError.UnexpectedAnswer -> UiText.of(R.string.library_search_unexpected)
}

fun DownloadError.toUiText(): UiText = when (this) {
    DownloadError.CantConnect -> UiText.of(R.string.library_download_cant_connect)

    DownloadError.StartOver -> UiText.of(R.string.library_download_start_over)

    is DownloadError.ServerBusy -> UiText.of(R.string.library_download_server_busy, code)

    is DownloadError.Gone -> UiText.of(R.string.library_download_gone, code)

    is DownloadError.NoSpace -> UiText.of(
        R.string.library_download_no_space,
        UiText.of(R.string.common_megabytes, Formats.megabytes(neededBytes)),
        UiText.of(R.string.common_megabytes, Formats.megabytes(keptFreeBytes)),
    )

    DownloadError.Interrupted -> UiText.of(R.string.library_download_interrupted)

    DownloadError.StoppedEarly -> UiText.of(R.string.library_download_stopped_early)

    DownloadError.Empty -> UiText.of(R.string.library_download_empty)

    DownloadError.CantSave -> UiText.of(R.string.library_download_cant_save)

    is DownloadError.Unexpected -> UiText.of(R.string.library_download_unexpected, type)
}

/** A podcast's last refresh error as kept in the database. */
fun storedFeedError(text: String): UiText = FeedError.decode(text)?.toUiText() ?: UiText.Raw(text)

/** An episode's download error as kept in the database. */
fun storedDownloadError(text: String): UiText = DownloadError.decode(text)?.toUiText() ?: UiText.Raw(text)

/** The re-transcription queue's state in a line, for the podcast page and Settings. */
@Composable
fun RetranscriptionStatus.asText(): String {
    val current = currentTitle?.let { title ->
        percent?.let { stringResource(R.string.library_retranscribing_percent, title, it) }
            ?: stringResource(R.string.library_retranscribing, title)
    }
    val rest = when {
        waiting <= 0 -> null
        current == null -> pluralStringResource(R.plurals.library_retranscribe_waiting, waiting, waiting)
        else -> pluralStringResource(R.plurals.library_retranscribe_more_waiting, waiting, waiting)
    }
    val line = listOfNotNull(current, rest).joinToString(stringResource(R.string.common_separator))
    return stringResource(R.string.library_retranscribe_while_open, line)
}
