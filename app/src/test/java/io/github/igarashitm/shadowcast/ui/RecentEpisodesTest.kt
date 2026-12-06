package io.github.igarashitm.shadowcast.ui

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.data.Episode
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Recent list's cards: each says where the episode stands, when it was published (#79), and opens or goes. */
@RunWith(AndroidJUnit4::class)
class RecentEpisodesTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private fun episode(id: String) = Episode(id, Uri.parse("file:///$id.mp3"), "Episode $id", durationMs = 600_000)

    private fun show(episodes: List<Episode>) {
        compose.setContent {
            MaterialTheme {
                RecentEpisodes(episodes, onOpenEpisode = { calls += "open ${it.id}" }, onDelete = {
                    calls +=
                        "remove ${it.id}"
                })
            }
        }
    }

    @Test
    fun anEmptyListSaysHowToStart() {
        show(emptyList())
        compose.onNodeWithText("Open a podcast episode", substring = true).assertExists()
    }

    @Test
    fun eachCardSaysWhereTheEpisodeStandsAndWhenItWasPublished() {
        val threeDaysAgo = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(3)
        show(
            listOf(
                episode("a").copy(positionMs = 60_000, transcribedMs = 150_000, publishedAt = threeDaysAgo),
                episode("b").copy(playedAt = 1L, transcriptComplete = true),
                episode("c"),
            ),
        )
        compose.onNodeWithText("1:00 / 10:00 · Transcript 25% · Published 3 days ago").assertExists()
        compose.onNodeWithText("Played · 0:00 / 10:00 · Transcript ready").assertExists()
        compose.onNodeWithText("0:00 / 10:00 · Not transcribed yet").assertExists()
    }

    @Test
    fun aCardOpensItsEpisodeAndRemoveTakesItOff() {
        show(listOf(episode("a")))
        compose.onNodeWithText("Episode a").performClick()
        compose.onNodeWithText("Remove").performClick()
        assertEquals(listOf("open a", "remove a"), calls)
    }
}
