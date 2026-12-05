package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.data.PlayedRules
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptView
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The player's transcript list on the JVM: what it marks, dims, opens at and follows. Phrase n is
 * "Phrase n says wordn." from n * 5 s, so far phrases start off screen.
 */
@RunWith(AndroidJUnit4::class)
class TranscriptListTest {
    @get:Rule
    val compose = createComposeRule()

    private val segments = (0 until 40).map { i ->
        val start = i * 5_000L
        val texts = listOf("Phrase", "$i", "says", "word$i.")
        TranscriptSegment(
            i,
            start,
            start + 4_000,
            texts.mapIndexed { w, text -> TranscriptWord(i * 4 + w, text, start + w * 1_000, i) },
        )
    }
    private val words = segments.flatMap { it.words }

    private fun viewAt(positionMs: Long, playing: Boolean = false, hold: Boolean = false) =
        TranscriptView.of(segments, words, positionMs, playing, selecting = false, hold = hold)

    private fun show(
        view: () -> TranscriptView,
        opening: () -> String? = {
            "episode"
        },
        onTap: (TranscriptWord) -> Unit = {},
    ) {
        compose.setContent {
            MaterialTheme {
                Transcript(
                    segments = segments,
                    view = view(),
                    loopSegment = null,
                    selection = null,
                    opening = opening(),
                    onWordTap = onTap,
                    onGapTap = {},
                    onWordLongPress = {},
                    onSelectionDrag = {},
                    onSelectionEnd = {},
                    translations = emptyMap(),
                    onRenameSpeaker = { _, _ -> },
                    unspaced = false,
                    autoSpeakers = emptySet(),
                    onRejectSpeaker = {},
                    adsBefore = emptyMap(),
                )
            }
        }
    }

    private fun heard(value: Boolean) = SemanticsMatcher.expectValue(Heard, value)

    @Test
    fun opensAtTheSavedPhraseWithThePreviousOneOnTop() {
        show({ viewAt(30 * 5_000L + 1_500) })
        compose.onNodeWithText("word30.").assertIsDisplayed()
        compose.onNodeWithText("word29.").assertIsDisplayed()
        compose.onNodeWithText("word0.").assertDoesNotExist()
    }

    @Test
    fun anEpisodeInThePlayerOpensWhereThePlayerIs() {
        val saved = 39 * 5_000L
        val player = 20 * 5_000L + 500
        val position = PlayedRules.openPosition(saved, playerMs = player, durationMs = 200_000, played = true)
        show({ viewAt(position) })
        compose.onNodeWithText("word20.").assertIsDisplayed()
        compose.onNodeWithText("word39.").assertDoesNotExist()
    }

    @Test
    fun opensOnlyOncePerEpisode() {
        var position by mutableStateOf(25 * 5_000L)
        show({ viewAt(position) })
        compose.onNodeWithText("word25.").assertIsDisplayed()
        position = 0
        compose.waitForIdle()
        compose.onNodeWithText("word25.").assertIsDisplayed()
        compose.onNodeWithText("word0.").assertDoesNotExist()
    }

    @Test
    fun aHeldTranscriptWaitsAndOpensOnceItsTimesAreKnown() {
        var hold by mutableStateOf(true)
        show({ viewAt(30 * 5_000L, hold = hold) })
        compose.onNodeWithText("word0.").assertIsDisplayed()
        hold = false
        compose.waitForIdle()
        compose.onNodeWithText("word30.").assertIsDisplayed()
    }

    @Test
    fun dimsTheHeardPhrasesButNotThePlayingOne() {
        show({ viewAt(2 * 5_000L + 1_500) })
        compose.onNode(hasText("word1.") and hasAnyAncestor(heard(true))).assertExists()
        compose.onNode(hasText("word2.") and hasAnyAncestor(heard(false))).assertExists()
        compose.onNode(hasText("word3.") and hasAnyAncestor(heard(false))).assertExists()
    }

    @Test
    fun readsOutTheWordBeingSpoken() {
        show({ viewAt(2 * 5_000L + 2_500) })
        compose.onNodeWithContentDescription("Now playing: says").assertIsDisplayed()
    }

    @Test
    fun followsPlaybackToAPhraseOffScreen() {
        var position by mutableStateOf(500L)
        show({ viewAt(position, playing = true) })
        compose.onNodeWithText("word35.").assertDoesNotExist()
        position = 35 * 5_000L + 500
        compose.waitForIdle()
        compose.onNodeWithText("word35.").assertIsDisplayed()
    }

    @Test
    fun doesNotFollowWhilePaused() {
        var position by mutableStateOf(500L)
        show({ viewAt(position, playing = false) })
        position = 35 * 5_000L + 500
        compose.waitForIdle()
        compose.onNodeWithText("word35.").assertDoesNotExist()
    }

    @Test
    fun tappingAWordGivesItsTime() {
        var tapped: TranscriptWord? = null
        show({ viewAt(0) }, onTap = { tapped = it })
        compose.onNodeWithText("word1.").performClick()
        assertEquals(5_000L + 3_000, tapped?.startMs)
    }
}
