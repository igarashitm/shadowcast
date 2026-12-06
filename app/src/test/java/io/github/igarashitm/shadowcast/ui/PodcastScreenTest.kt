package io.github.igarashitm.shadowcast.ui

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.EpisodeFilter
import io.github.igarashitm.shadowcast.data.db.DownloadState
import io.github.igarashitm.shadowcast.data.db.PodcastEntity
import io.github.igarashitm.shadowcast.feed.FeedError
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A podcast's page on the JVM: what its episode rows and dialogs ask of their owner. */
@RunWith(AndroidJUnit4::class)
class PodcastScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val audio = "https://example.com/a.mp3"
    private val downloaded =
        Episode(
            id = "d",
            uri = Uri.parse("file:///d.mp3"),
            title = "Downloaded one",
            durationMs = 60_000,
            audioUrl = audio,
        )
    private val notDownloaded =
        Episode(id = "n", uri = null, title = "Not downloaded", durationMs = 60_000, audioUrl = audio)
    private val downloading = notDownloaded.copy(
        id = "q",
        title = "Downloading one",
        download = DownloadState.Downloading,
    )

    private fun show(detail: PodcastDetail) {
        compose.setContent {
            MaterialTheme {
                PodcastScreen(
                    detail = detail,
                    onBack = {},
                    onRefresh = {},
                    onUnsubscribe = { calls += "unsubscribe" },
                    onOpenEpisode = { calls += "open ${it.id}" },
                    onShowEpisode = { calls += "show ${it.id}" },
                    onSetPlayed = { e, played -> calls += "played ${e.id} $played" },
                    onDownload = { calls += "download ${it.id}" },
                    onCancelDownload = { calls += "cancel ${it.id}" },
                    onDeleteDownload = { calls += "delete ${it.id}" },
                    onSetQueued = { e, queued -> calls += "queued ${e.id} $queued" },
                    onMarkAllPlayed = {},
                    onSetAutoDownload = { _, _ -> },
                    onSetQueueMode = {},
                    onSetLanguage = {},
                    onPlayNext = { calls += "next ${it.id}" },
                    onMarkOlderPlayed = { calls += "mark older" },
                    onDismissMarkOlderPlayed = { calls += "keep all" },
                    onDismissMessage = {},
                    retranscription = Retranscription(null, {}, {}),
                    onEpisodeFilter = { calls += "filter $it" },
                    onEpisodeSort = {},
                )
            }
        }
    }

    private fun rowMenu() = compose.onNode(hasText("⋮") and !hasAnySibling(hasText("Refresh"))).performClick()

    private fun detail(vararg episodes: Episode) =
        PodcastDetail(null, episodes.toList(), refreshing = false, message = null)

    @Test
    fun tappingAnEpisodeOpensItOrDownloadsIt() {
        show(detail(downloaded, notDownloaded, downloading))
        compose.onNodeWithText("Downloaded one").performClick()
        compose.onNodeWithText("Not downloaded").performClick()
        compose.onNodeWithText("Downloading one").performClick()
        assertEquals(listOf("open d", "download n"), calls)
    }

    @Test
    fun theRowMenuOffersWhatTheEpisodeAllows() {
        show(detail(notDownloaded))
        rowMenu()
        compose.onNodeWithText("Add to Up Next").performClick()
        rowMenu()
        compose.onNodeWithText("Play next").performClick()
        rowMenu()
        compose.onNodeWithText("Download").performClick()
        rowMenu()
        compose.onNodeWithText("Mark as played").performClick()
        assertEquals(listOf("queued n true", "next n", "download n", "played n true"), calls)
    }

    @Test
    fun aDownloadedEpisodesMenuDeletesItsDownload() {
        show(detail(downloaded))
        rowMenu()
        compose.onNodeWithText("Delete download").performClick()
        assertEquals(listOf("delete d"), calls)
    }

    @Test
    fun aFilterHidingEveryEpisodeOffersToClearIt() {
        val played = notDownloaded.copy(playedAt = 1)
        show(detail(played).copy(filter = EpisodeFilter.Unplayed, shown = emptyList()))
        compose.onNodeWithText("Its 1 episode is played.").assertExists()
        compose.onNodeWithText("Clear filters").performClick()
        assertEquals(listOf("filter All"), calls)
    }

    @Test
    fun justSubscribedOffersToMarkTheBackCatalogPlayed() {
        show(detail(notDownloaded, downloaded).copy(offerMarkOlderPlayed = true))
        compose.onNodeWithText("Keep all unplayed").performClick()
        compose.onNodeWithText("Mark older as played").performClick()
        assertEquals(listOf("keep all", "mark older"), calls)
    }

    @Test
    fun unsubscribingAsksFirst() {
        show(detail(notDownloaded))
        compose.onNode(hasText("⋮") and hasAnySibling(hasText("Refresh"))).performClick()
        compose.onNodeWithText("Unsubscribe").performClick()
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithText("Unsubscribe?").assertExists()
        compose.onNodeWithText("Unsubscribe").performClick()
        assertEquals(listOf("unsubscribe"), calls)
    }

    private val podcast = PodcastEntity(
        feedUrl = "https://example.com/feed",
        title = "Small Talk",
        author = null,
        description = null,
        link = null,
        artworkUrl = null,
        etag = null,
        lastModified = null,
        subscribedAt = 1L,
        lastRefreshedAt = null,
    )

    @Test
    fun aFailedRefreshSaysWhatHappenedAndWhatToDo() {
        val failed = podcast.copy(lastRefreshError = FeedError.HttpStatus(404).encode())
        show(PodcastDetail(failed, emptyList(), false, null))
        compose.onNodeWithText(
            "Last refresh failed: The server answered 404. The feed doesn't exist at this address. Check the URL.",
        ).assertExists()
    }

    @Test
    fun theStatusSaysHowManyDownloadsAreKeptOrThatTheyreOff() {
        show(PodcastDetail(podcast.copy(keepLatest = 5), emptyList(), false, null))
        compose.onNodeWithText("keeps the newest 5 downloaded", substring = true).assertExists()
    }

    @Test
    fun automaticDownloadsOffIsSaid() {
        show(PodcastDetail(podcast.copy(autoDownload = false), emptyList(), false, null))
        compose.onNodeWithText("automatic downloads off", substring = true).assertExists()
        compose.onNodeWithText("Last refresh failed", substring = true).assertDoesNotExist()
    }
}
