package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The player's transport bar on the JVM: seeking only when the slider is let go, and its buttons. */
@RunWith(AndroidJUnit4::class)
class TransportTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val actions = TransportActions(
        seek = { calls += "seek $it" },
        toggleLoop = { calls += "loop" },
        previousPhrase = { calls += "previous" },
        rewind = { calls += "rewind" },
        togglePlay = { calls += "play" },
        nextPhrase = { calls += "next" },
        setSpeed = { calls += "speed $it" },
    )
    private val slider = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    private fun show(state: PlayerState, repeatGap: Boolean = false) {
        compose.setContent { MaterialTheme { Transport(state, actions, repeatGap) } }
    }

    @Test
    fun draggingTheSliderSeeksOnceWhenLetGo() {
        show(PlayerState(durationMs = 60_000, positionMs = 6_000))
        compose.onNode(slider).performTouchInput {
            swipeRight(startX = left + 10f, endX = right - 10f, durationMillis = 500)
        }
        compose.waitForIdle()
        assertEquals(calls.toString(), 1, calls.size)
        val ms = calls.single().removePrefix("seek ").toLong()
        assertTrue("near the end: $ms", ms > 50_000)
    }

    @Test
    fun accessibilitySetsThePositionDirectly() {
        show(PlayerState(durationMs = 60_000))
        compose.onNode(slider).performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        assertEquals(listOf("seek 30000"), calls)
    }

    @Test
    fun anUnknownDurationCantBeSeeked() {
        show(PlayerState())
        compose.onNodeWithText("--:--").assertExists()
        compose.onNode(slider).performTouchInput { swipeRight() }
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun theButtonsAskForTheirActions() {
        show(PlayerState(durationMs = 60_000, speed = 0.85f))
        for (button in listOf("Loop the phrase", "Previous phrase", "Back 3 seconds", "Play", "Next phrase")) {
            compose.onNodeWithContentDescription(button).performClick()
        }
        compose.onNodeWithText("0.85x", substring = true).performClick()
        assertEquals(listOf("loop", "previous", "rewind", "play", "next", "speed 1.0"), calls)
    }

    @Test
    fun playingAndLoopingAreShown() {
        show(PlayerState(durationMs = 60_000, isPlaying = true, loopSegment = 2))
        compose.onNodeWithContentDescription("Pause").assertExists()
        compose.onNodeWithContentDescription("Stop looping the phrase").assertExists()
    }

    @Test
    fun aPauseToRepeatPauseIsToldFromAnOrdinaryOne() {
        show(PlayerState(durationMs = 60_000), repeatGap = true)
        compose.onNodeWithContentDescription("Play").assertDoesNotExist()
        compose.onNodeWithContentDescription("Play (pausing for you to repeat)").performClick()
        assertEquals(listOf("play"), calls)
    }
}
