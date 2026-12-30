package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.lookup.AnswerLine
import io.github.igarashitm.shadowcast.lookup.AnswerSection
import io.github.igarashitm.shadowcast.lookup.LookupCard
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupRequest
import io.github.igarashitm.shadowcast.lookup.LookupSource
import io.github.igarashitm.shadowcast.lookup.LookupStack
import io.github.igarashitm.shadowcast.lookup.LookupStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Reaching the end of a long lookup card by dragging, on a phone-sized screen. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class LookupSheetScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private val english = LookupLanguage.ENGLISH
    private var stack by mutableStateOf(card(1))
    private var dismissed = 0

    private fun card(lines: Int, picked: Boolean = false): LookupStack {
        val dictionary = AnswerSection.Dictionary(
            "English Wiktionary",
            (1..lines).map { AnswerLine("$it", "meaning $it", english) },
            "CC BY-SA",
        )
        val inContext = AnswerSection.InContext(
            LookupSource.GeminiNano,
            listOf(AnswerLine(null, "see · verb", english), AnswerLine("1", "to look", english)),
        )
        return LookupStack.of(
            LookupCard(
                LookupRequest("saw", "I saw him.", null, english, english),
                LookupStatus.Answer(listOfNotNull(dictionary, inContext.takeIf { picked }), done = picked),
            ),
        )
    }

    private fun show(first: LookupStack) {
        stack = first
        compose.setContent {
            MaterialTheme {
                LookupSheet(
                    stack,
                    LookupSheetActions(
                        onLanguage = {},
                        onBack = {},
                        onBackTo = {},
                        onWordLongPress = { _, _ -> },
                        onWordDrag = { _, _ -> },
                        onLookUpSelection = {},
                        onClearSelection = {},
                        onPlayHere = {},
                        onSpeak = {},
                        onAcceptOffer = {},
                        onDismissOffer = {},
                        onDismiss = { dismissed++ },
                    ),
                    askGemini = {},
                )
            }
        }
        compose.waitForIdle()
    }

    private val sheet
        get() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))

    private val top get() = sheet.fetchSemanticsNode().positionInRoot.y

    /** Drags by [dy] from a point always inside the sheet's visible part, then lifts the finger. */
    private fun drag(dy: Float) = sheet.performTouchInput {
        down(Offset(centerX, 900f))
        repeat(10) { moveBy(Offset(0f, dy / 10)) }
        up()
    }

    private fun askGemini() = compose.onNodeWithText("Ask Gemini (test)")

    /** Flings the sheet by [dy], open by default, and has the card become [grown] after [frames], still on its way. */
    private fun growWhileOpening(grown: LookupStack, frames: Int = 3, dy: Float = -700f) {
        compose.mainClock.autoAdvance = false
        drag(dy)
        repeat(frames) { compose.mainClock.advanceTimeByFrame() }
        stack = grown
        compose.mainClock.advanceTimeBy(2_000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test
    fun theEndStaysReachableWhenTheCardGrowsWhileTheSheetOpens() {
        show(card(13))
        val half = top
        assertTrue("a long card opens at half height", half > 0f)
        growWhileOpening(card(25, picked = true))
        assertEquals("fully open", 0f, top)

        repeat(4) { drag(-700f) }
        askGemini().assertIsDisplayed()
    }

    @Test
    fun theEndStaysReachableWheneverTheCardChangesAndWithLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        show(card(6))
        for (frames in listOf(0, 1, 2, 5, 10, 20)) {
            growWhileOpening(card(20, picked = true), frames)
            repeat(8) { drag(-700f) }
            askGemini().assertIsDisplayed()

            growWhileOpening(card(1), frames, dy = -300f)
            compose.onNodeWithText("CC BY-SA").assertIsDisplayed()
            assertTrue("a short card isn't left hanging above its height", top > 0f)
            stack = card(6)
            compose.waitForIdle()
        }
        assertEquals(0, dismissed)
    }

    @Test
    fun aFullyOpenSheetScrollsToTheEndAndStaysThereAfterRelease() {
        show(card(13))
        growWhileOpening(card(18, picked = true))
        repeat(3) { drag(-700f) }
        compose.waitForIdle()
        askGemini().assertIsDisplayed()
        assertEquals("still fully open", 0f, top)

        stack = card(30, picked = true)
        compose.waitForIdle()
        repeat(4) { drag(-700f) }
        compose.waitForIdle()
        askGemini().assertIsDisplayed()
        assertEquals("still fully open", 0f, top)
    }

    @Test
    fun aNestedCardAndTheWayBackKeepTheirEndsReachable() {
        show(card(13, picked = true))
        growWhileOpening(stack.push(card(25, picked = true).top))
        repeat(4) { drag(-700f) }
        askGemini().assertIsDisplayed()
        growWhileOpening(requireNotNull(stack.back()))
        repeat(2) { drag(-700f) }
        askGemini().assertIsDisplayed()
    }

    @Test
    fun theSheetStillGoesBackToHalfHeightAndThenAwayAfterThat() {
        show(card(13))
        val half = top
        growWhileOpening(card(25, picked = true))

        drag(500f)
        compose.waitForIdle()
        assertEquals("half height again", half, top)
        stack = card(30, picked = true)
        compose.waitForIdle()
        assertEquals("and stays there when the card grows", half, top)
        drag(700f)
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun aShortCardOpensNoTallerThanItIs() {
        show(card(1))
        val short = top
        stack = card(25, picked = true)
        compose.waitForIdle()
        repeat(4) { drag(-700f) }
        askGemini().assertIsDisplayed()
        stack = card(1)
        compose.waitForIdle()
        assertEquals("back to a short card", short, top)
    }
}
