package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.ai.LlmChoice
import io.github.igarashitm.shadowcast.ai.LlmModel
import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.dictionary.DictionaryPackInfo
import io.github.igarashitm.shadowcast.lookup.LookupCard
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupRequest
import io.github.igarashitm.shadowcast.lookup.LookupStack
import io.github.igarashitm.shadowcast.lookup.LookupStatus
import io.github.igarashitm.shadowcast.speaker.ModelFailure
import io.github.igarashitm.shadowcast.speaker.ModelState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The lookup sheet's offers: the dictionary the first lookup would use (#50, #65), and an
 * on-device model (#43) at first use or for the lookup's language, whose download shows on the card.
 */
@RunWith(AndroidJUnit4::class)
class LookupSheetOffersTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val actions = LookupSheetActions(
        onLanguage = {},
        onBack = {},
        onBackTo = {},
        onWordLongPress = { _, _ -> },
        onWordDrag = { _, _ -> },
        onLookUpSelection = {},
        onClearSelection = {},
        onPlayHere = {},
        onSpeak = {},
        onAcceptOffer = { calls += "dictionary" },
        onDismissOffer = { calls += "not now" },
        onAcceptLlmOffer = { calls += "model" },
        onDismissLlmOffer = { calls += "no model" },
        onDismiss = {},
    )
    private val stack = LookupStack.of(
        LookupCard(
            LookupRequest(
                "piece of cake",
                "It was a piece of cake.",
                null,
                LookupLanguage.ENGLISH,
                LookupLanguage.ENGLISH,
            ),
            LookupStatus.Loading,
        ),
    )
    private val pack = DictionaryPackInfo("en-en", "English Wiktionary", "en", "en", null, 5_000_000, null, "CC BY-SA")
    private val model = LlmModels.OFFERED.first { it.role == LlmModel.Role.DEFAULT }

    private fun show(
        offer: DictionaryPackInfo? = null,
        llmOffer: LlmChoice.Offer? = null,
        llmState: ModelState? = null,
    ) {
        compose.setContent { MaterialTheme { LookupSheet(stack, actions, offer, null, llmOffer, llmState) } }
    }

    @Test
    fun theDictionaryOfferNamesThePackAndItsSize() {
        show(offer = pack)
        compose.onNodeWithText("Get the English Wiktionary dictionary (5 MB)", substring = true).assertExists()
        compose.onNodeWithText("Download").performClick()
        compose.onNodeWithText("Not now").performClick()
        assertEquals(listOf("dictionary", "not now"), calls)
    }

    @Test
    fun theFirstModelOfferCanBeTakenOrDismissed() {
        show(llmOffer = LlmChoice.Offer.FirstUse(model))
        compose.onNodeWithText("Explain in context on this device with ${model.name}", substring = true).assertExists()
        compose.onNodeWithText("Download").performClick()
        compose.onNodeWithText("✕").performClick()
        assertEquals(listOf("model", "no model"), calls)
    }

    @Test
    fun aModelBetterForTheLanguageSaysForWhich() {
        show(llmOffer = LlmChoice.Offer.BetterFor(model, "ja"))
        compose.onNodeWithText("${model.name} explains Japanese better", substring = true).assertExists()
    }

    @Test
    fun aDownloadShowsItsProgressWithoutButtons() {
        show(llmOffer = LlmChoice.Offer.FirstUse(model), llmState = ModelState.Downloading(25, 100))
        compose.onNodeWithText("Downloading ${model.name}… 25%").assertExists()
        compose.onNodeWithText("Download").assertDoesNotExist()
    }

    @Test
    fun aFailedDownloadSaysWhatToDoAndOffersItAgain() {
        show(
            llmOffer = LlmChoice.Offer.FirstUse(model),
            llmState = ModelState.Failed(ModelFailure.Download(model.name, "timeout")),
        )
        compose.onNodeWithText(
            "Couldn't download ${model.name}. Check your connection",
            substring = true,
        ).assertExists()
        compose.onNodeWithText("Download").performClick()
        assertEquals(listOf("model"), calls)
    }

    @Test
    fun theJapaneseModelsOfferShowsItsSizeAndLicence() {
        show(llmOffer = LlmChoice.Offer.Japanese(LlmModels.LFM))
        compose.onNodeWithText(
            "Explain the word in Japanese on this device with LFM2.5 1.2B JP (731 MB, LFM Open License v1.0, beta).",
        ).assertExists()
        compose.onNodeWithText("Licence").performClick()
        compose.onNodeWithText("TERMS AND CONDITIONS FOR USE", substring = true).assertExists()
        compose.onNodeWithText("Close").performClick()
        assertEquals("reading it downloads nothing", emptyList<String>(), calls)
        compose.onNodeWithText("Download").performClick()
        assertEquals(listOf("model"), calls)
    }
}
