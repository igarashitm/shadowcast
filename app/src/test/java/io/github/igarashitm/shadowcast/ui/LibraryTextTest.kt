package io.github.igarashitm.shadowcast.ui

import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.download.DownloadError
import io.github.igarashitm.shadowcast.feed.FeedError
import io.github.igarashitm.shadowcast.feed.SearchError
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryTextTest {
    private val feedErrors = listOf(
        FeedError.Unreachable("feeds.example.com"),
        FeedError.HttpStatus(404),
        FeedError.TooLarge,
        FeedError.Interrupted,
        FeedError.NotAFeed,
        FeedError.NotOpml,
        FeedError.NotAnAddress,
        FeedError.NoFeed,
        FeedError.FileUnreadable,
    )

    private val downloadErrors = listOf(
        DownloadError.CantConnect,
        DownloadError.StartOver,
        DownloadError.ServerBusy(503),
        DownloadError.Gone(410),
        DownloadError.NoSpace(120_000_000, 500_000_000),
        DownloadError.Interrupted,
        DownloadError.StoppedEarly,
        DownloadError.Empty,
        DownloadError.CantSave,
        DownloadError.Unexpected("IllegalStateException"),
    )

    private val searchErrors =
        listOf(SearchError.DirectoryStatus(500), SearchError.Unreachable, SearchError.UnexpectedAnswer)

    @Test
    fun everyMessageGetsTheArgumentsItsTranslationsShow() {
        for (error in feedErrors) StringResources.assertFits(error.toUiText())
        for (error in downloadErrors) StringResources.assertFits(error.toUiText())
        for (error in searchErrors) StringResources.assertFits(error.toUiText())
    }

    @Test
    fun feedHttpStatusesAreGroupedByWhatTheUserCanDo() {
        fun message(code: Int) = StringResources.name((FeedError.HttpStatus(code).toUiText() as UiText.Res).id)

        assertEquals("library_feed_http_refused", message(401))
        assertEquals("library_feed_http_refused", message(403))
        assertEquals("library_feed_http_not_found", message(404))
        assertEquals("library_feed_http_not_found", message(410))
        assertEquals("library_feed_http_server", message(500))
        assertEquals("library_feed_http_server", message(599))
        assertEquals("library_feed_http_other", message(418))
        assertEquals(listOf<Any>(418), (FeedError.HttpStatus(418).toUiText() as UiText.Res).args)
    }

    @Test
    fun aDirectoryThatLimitsUsSaysToTryLater() {
        assertEquals(UiText.of(R.string.library_search_rate_limited), SearchError.DirectoryStatus(403).toUiText())
        assertEquals(UiText.of(R.string.library_search_rate_limited), SearchError.DirectoryStatus(429).toUiText())
        assertEquals(UiText.of(R.string.library_search_status, 500), SearchError.DirectoryStatus(500).toUiText())
    }

    @Test
    fun noSpaceSaysHowMuchIsNeededAndKeptFreeInMegabytes() {
        val text = DownloadError.NoSpace(120_000_000, 500_000_000).toUiText() as UiText.Res

        assertEquals(R.string.library_download_no_space, text.id)
        assertEquals(
            listOf(
                UiText.of(R.string.common_megabytes, Formats.megabytes(120_000_000)),
                UiText.of(R.string.common_megabytes, Formats.megabytes(500_000_000)),
            ),
            text.args,
        )
    }

    @Test
    fun storedErrorsAreShownInTheCurrentLanguageAndOldRowsAsWritten() {
        for (error in feedErrors) assertEquals(error.toUiText(), storedFeedError(error.encode()))
        for (error in downloadErrors) assertEquals(error.toUiText(), storedDownloadError(error.encode()))

        assertEquals(UiText.Raw("Couldn't reach the server"), storedFeedError("Couldn't reach the server"))
        assertEquals(UiText.Raw("Download failed: HTTP 500"), storedDownloadError("Download failed: HTTP 500"))
    }
}
