package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.debug.DebugLog
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Debug page and its benchmarks in a short, wide window, such as a tablet's in PC mode. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w960dp-h360dp-land")
class DebugScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val asrActions = BenchmarkActions({}, {}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}, {})
    private val llmActions = LlmBenchmarkActions({}, {}, {}, {}, {}, {}, {})
    private val translationActions = TranslationBenchmarkActions({}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {})
    private val list = hasScrollToIndexAction()

    @Before
    fun fillTheLog() {
        DebugLog.clear()
        for (i in 1..50) DebugLog.i("Test", "line $i.")
    }

    @After
    fun clearTheLog() = DebugLog.clear()

    private fun show() = compose.setContent {
        MaterialTheme {
            Box(Modifier.height(300.dp)) {
                DebugScreen(
                    onBack = {},
                    hasTestPodcast = true,
                    onOpenTestPodcast = {},
                    onTimingReport = {},
                    onSpeakerReport = {},
                    geminiPath = "",
                    onGeminiPath = {},
                    slowParakeet = false,
                    onSlowParakeet = {},
                    centerSpeakers = false,
                    onCenterSpeakers = {},
                    benchmark = BenchmarkState(),
                    benchmarkActions = asrActions,
                    onOpenBenchmark = {},
                    llmBenchmark = LlmBenchmarkState(),
                    llmBenchmarkActions = llmActions,
                    translationBenchmark = TranslationBenchmarkState(),
                    translationBenchmarkActions = translationActions,
                )
            }
        }
    }

    private fun line(i: Int) = compose.onNodeWithText("line $i.", substring = true)

    private fun scrollToLine(i: Int) = compose.onNode(list).performScrollToNode(hasText("line $i.", substring = true))

    @Test
    fun everyControlAndTheLogCanBeReached() {
        show()
        compose.onNodeWithText("Show diagnostics on player screen").assertIsDisplayed()
        for (button in listOf("Copy all", "Timing report", "LLM lookup benchmark…", "Translation benchmark…")) {
            compose.onNodeWithText(button).performScrollTo().assertIsDisplayed()
        }
        scrollToLine(50)
        line(50).assertIsDisplayed()
    }

    @Test
    fun newLinesAreFollowedOnlyAtTheEnd() {
        show()
        DebugLog.i("Test", "line 51.")
        compose.onNodeWithText("Show diagnostics on player screen").assertIsDisplayed()

        scrollToLine(20)
        DebugLog.i("Test", "line 52.")
        line(20).assertIsDisplayed()

        scrollToLine(52)
        DebugLog.i("Test", "line 53.")
        line(53).assertIsDisplayed()
    }

    @Test
    fun theBenchmarksButtonsCanBeReached() {
        show()
        for (benchmark in listOf("ASR benchmark…", "LLM lookup benchmark…", "Translation benchmark…")) {
            compose.onNodeWithText(benchmark).performScrollTo().performClick()
            compose.onNodeWithText("Close").assertIsDisplayed()
            compose.onNodeWithText("Run").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Close").performClick()
            compose.onNodeWithText("Close").assertDoesNotExist()
        }
    }
}
