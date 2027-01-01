package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.ai.LlmChoice
import io.github.igarashitm.shadowcast.asr.Engine
import io.github.igarashitm.shadowcast.asr.ModelAdvisor
import io.github.igarashitm.shadowcast.dictionary.DictionaryPackInfo
import io.github.igarashitm.shadowcast.dictionary.DictionaryPacks
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.settings.Settings
import io.github.igarashitm.shadowcast.speaker.ModelState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Settings on the JVM: the lookup language and its dictionary offer (#82), and switches writing their own setting. */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private var settings by mutableStateOf(Settings())
    private val enJa: DictionaryPackInfo = requireNotNull(DictionaryPacks.of("en-ja"))

    private fun show(
        offers: List<DictionaryPackInfo> = emptyList(),
        chooseLanguage: ((String) -> Unit)? = null,
        contentLanguages: Set<String> = setOf("en"),
        caution: ModelAdvisor.Caution? = null,
        canExplainInJapanese: Boolean = false,
    ) {
        compose.setContent {
            MaterialTheme {
                SettingsScreen(
                    settings = settings,
                    onChange = { change -> settings = change(settings) },
                    exportMessage = null,
                    onExportOpml = {},
                    speakerModels = SpeakerModelsState(ModelState.Missing, ModelState.Missing, {}, {}, {}),
                    parakeetModels = ParakeetModelsState(
                        emptyMap(),
                        caution,
                        {},
                        {},
                        {},
                    ),
                    dictionaries = DictionariesState(
                        states = emptyMap(),
                        releases = emptyMap(),
                        onCheckNow = {},
                        onDownload = {},
                        onDelete = {},
                        contentLanguages = contentLanguages,
                        offers = offers,
                        onChooseLookupLanguage = chooseLanguage,
                        onAcceptOffer = { calls += "accept" },
                        onDeclineOffer = { calls += "decline" },
                    ),
                    retranscription = EngineRetranscription(emptyList(), null, {}, {}),
                    onBack = {},
                    onDeviceModels = OnDeviceModelsState(
                        emptyMap(),
                        LlmChoice.advise(8_000_000_000),
                        {},
                        { calls += "download ${it.id}" },
                        {},
                        canExplainInJapanese,
                    ),
                )
            }
        }
    }

    private fun chooseLookupLanguage(language: LookupLanguage) {
        compose.onNodeWithText("Lookup language").performScrollTo().performClick()
        compose.onNodeWithText(language.displayName).performClick()
    }

    @Test
    fun choosingALookupLanguageGoesThroughTheOfferCheck() {
        show(chooseLanguage = { calls += "language $it" })
        chooseLookupLanguage(LookupLanguage.JAPANESE)
        assertEquals(listOf("language ja"), calls)
        assertEquals("the owner saves it", "en", settings.lookupLanguage)
    }

    @Test
    fun standardIsTheRecommendedParakeetModelAndHighAccuracyCanCarryAWarning() {
        show(caution = ModelAdvisor.Caution.LowMemory(2_800_000_000))
        compose.onNodeWithText("Parakeet: Standard (recommended)").assertExists()
        compose.onNodeWithText("Parakeet: High accuracy").assertExists()
        compose.onNodeWithText("High accuracy needs about 1 GB", substring = true).assertExists()
    }

    @Test
    fun withoutAnOfferCheckTheLanguageIsSavedDirectly() {
        show()
        chooseLookupLanguage(LookupLanguage.JAPANESE)
        assertEquals("ja", settings.lookupLanguage)
    }

    @Test
    fun aMissingBilingualDictionaryIsOfferedWithItsSize() {
        show(offers = listOf(enJa))
        compose.onNodeWithText("Download the English → Japanese dictionary? (16 MB)").assertExists()
        compose.onNodeWithText("Not now").performClick()
        compose.onNode(hasText("Download") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf("decline", "accept"), calls)
    }

    @Test
    fun geminiNanoIsAnEngineOnlyWithTheDebugMenuOn() {
        show()
        compose.onNodeWithText("Engine").performScrollTo().performClick()
        compose.onNodeWithText("Gemini Nano").performClick()
        assertEquals(Engine.GEMINI_NANO, settings.engine)

        settings = Settings(debugMenu = false)
        compose.onNodeWithText("Engine").performClick()
        compose.onNodeWithText("ML Kit Basic").assertExists()
        compose.onNodeWithText("Gemini Nano").assertDoesNotExist()
    }

    @Test
    fun pauseToRepeatSwitchesItsOwnSetting() {
        show()
        val before = settings
        compose.onNodeWithText("Pause to repeat").performScrollTo().performClick()
        assertTrue(settings.shadowing != before.shadowing)
        assertEquals(before.copy(shadowing = settings.shadowing), settings)
    }

    @Test
    fun eachDictionarySaysWhatItIsUsedForWithTheCurrentLanguages() {
        settings = Settings(lookupLanguage = "ja")
        show(contentLanguages = setOf("en"))
        compose.onNodeWithText("Used for: English episodes, lookups in Japanese", substring = true)
            .performScrollTo().assertExists()
        compose.onNodeWithText(
            "Used for: English episodes, lookups in English, and as a translated fallback",
            substring = true,
        ).assertExists()
        compose.onNodeWithText(
            "Used for: Japanese episodes, lookups in English\nNot used with your current languages",
            substring = true,
        ).assertExists()
        compose.onNodeWithText("Load dictionary pack from file", substring = true).assertDoesNotExist()
    }

    @Test
    fun lookupsStartWithTheLanguageThenTheExplanationsInContext() {
        show()
        val titles = listOf(
            "Lookups",
            "Lookup language",
            "Explanations in context",
            "Gemini Nano, where available",
            "An on-device model (beta)",
            "Dictionaries",
        )
        compose.onNodeWithText("Lookups").performScrollTo()
        val tops = titles.map { title ->
            compose.onNodeWithText(title).fetchSemanticsNode().positionInRoot.y
        }
        assertEquals(tops.toString(), tops.sorted(), tops)
        compose.onNodeWithText("Explanations are in this language", substring = true).assertExists()
    }

    @Test
    fun theJapaneseModelShowsItsSizeAndLicenceOnlyWhereItCanRun() {
        settings = settings.copy(onDeviceLlm = true)
        show(canExplainInJapanese = true)
        compose.onNodeWithText("Japanese explanations of English").performScrollTo().assertExists()
        compose.onNodeWithText("LFM2.5 1.2B JP").assertExists()
        compose.onNodeWithText("731 MB", substring = true).assertTextContains("LFM Open License v1.0", substring = true)
    }

    @Test
    fun aDeviceThatCantRunTheJapaneseModelIsntOfferedIt() {
        settings = settings.copy(onDeviceLlm = true)
        show()
        compose.onNodeWithText("LFM2.5 1.2B JP").assertDoesNotExist()
    }
}
