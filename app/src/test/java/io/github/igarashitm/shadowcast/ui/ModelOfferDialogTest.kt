package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.asr.ModelAdvisor
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The first-use prompt for a Parakeet model (#40), with ML Kit Basic or Gemini Nano (#92) until then. */
@RunWith(AndroidJUnit4::class)
class ModelOfferDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private fun show(withGeminiNano: Boolean, caution: ModelAdvisor.Caution? = null) = compose.setContent {
        MaterialTheme {
            ModelOfferDialog(
                ModelOffer(caution, withGeminiNano),
                onChoose = { calls += it.id },
                onDecline = { calls += "not now" },
            )
        }
    }

    @Test
    fun onAGeminiNanoDeviceItSaysWhatTranscribesMeanwhileAndOffersBothSizes() {
        show(withGeminiNano = true)
        compose.onNodeWithText("English episodes are transcribed with Gemini Nano", substring = true).assertExists()
        compose.onNodeWithText("Standard (recommended)").assertExists()
        compose.onNodeWithText("High accuracy").performClick()
        compose.onNodeWithText("Download").performClick()
        compose.onNodeWithText("Not now").performClick()
        assertEquals(listOf(AsrModels.PARAKEET_LARGE.id, "not now"), calls)
    }

    @Test
    fun standardIsChosenAtFirstAndTheReasonGiven() {
        show(withGeminiNano = false)
        compose.onNodeWithText("136 MB instead of 661 MB", substring = true).assertExists()
        compose.onNodeWithText("Download").performClick()
        assertEquals(listOf(AsrModels.PARAKEET_SMALL.id), calls)
    }

    @Test
    fun aPoorFitForHighAccuracyIsSaid() {
        show(withGeminiNano = false, caution = ModelAdvisor.Caution.Slow(0.9, measured = false))
        compose.onNodeWithText("High accuracy would take about 0.9 s", substring = true).assertExists()
    }

    @Test
    fun elsewhereItNamesTheBuiltInRecognizer() {
        show(withGeminiNano = false)
        compose.onNodeWithText("built-in recognizer meanwhile", substring = true).assertExists()
        compose.onNodeWithText("Gemini Nano", substring = true).assertDoesNotExist()
    }
}
