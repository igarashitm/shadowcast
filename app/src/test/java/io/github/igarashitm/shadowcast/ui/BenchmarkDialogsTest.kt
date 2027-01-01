package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkSettings
import io.github.igarashitm.shadowcast.benchmark.BenchmarkSource
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Direction
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmarkSettings
import io.github.igarashitm.shadowcast.benchmark.TranslationModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What sets up a run can't be changed while one is going, so the dialogs show what is really being run. */
@RunWith(AndroidJUnit4::class)
class BenchmarkDialogsTest {
    @get:Rule
    val compose = createComposeRule()

    private val asrActions = BenchmarkActions({}, {}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}, {})
    private val asr = BenchmarkState(
        models = listOf(BenchmarkModelOption(AsrModels.ALL.first(), downloaded = true)),
        sources = listOf(BenchmarkSource("e", "Some episode", hasReference = false)),
        settings = AsrBenchmarkSettings(sourceId = "e"),
        referenceFile = "3 lines",
    )
    private val asrSetup = listOf("Some episode", "10:00", "20 min", "No file", "Another file…")

    @Test
    fun theAsrSetupIsLockedDuringARun() {
        compose.setContent {
            MaterialTheme {
                AsrBenchmarkDialog(asr.copy(busy = true).started("20 min from 10:00"), asrActions) {}
            }
        }
        for (text in asrSetup) compose.onNodeWithText(text).assertIsNotEnabled()
        compose.onNode(isToggleable()).assertIsNotEnabled()
        compose.onNodeWithText("Running: 20 min from 10:00").assertExists()
        compose.onNodeWithText("Cancel").assertIsEnabled()
        compose.onNodeWithText("Copy report").assertDoesNotExist()
    }

    @Test
    fun theAsrSetupCanBeChangedWithoutARun() {
        compose.setContent { MaterialTheme { AsrBenchmarkDialog(asr.copy(report = "r"), asrActions) {} } }
        for (text in asrSetup) compose.onNodeWithText(text).assertIsEnabled()
        compose.onNode(isToggleable()).assertIsEnabled()
        compose.onNodeWithText("Running", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Copy report").assertExists()
    }

    @Test
    fun theLlmSetupIsLockedDuringARun() {
        val actions = LlmBenchmarkActions({}, {}, {}, {}, {}, {}, {})
        compose.setContent {
            MaterialTheme { LlmBenchmarkDialog(LlmBenchmarkState(busy = true, geminiAvailable = true), actions) {} }
        }
        for (text in listOf("English", "Gemini Nano")) {
            compose.onNodeWithText(text, substring = text != "English").assertIsNotEnabled()
        }
        compose.onNode(isToggleable()).assertIsNotEnabled()
    }

    @Test
    fun theTranslationSetupIsLockedDuringARun() {
        val actions = TranslationBenchmarkActions({}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {})
        compose.setContent {
            MaterialTheme { TranslationBenchmarkDialog(TranslationBenchmarkState(busy = true), actions) {} }
        }
        val chips = TranslationBenchmark.VARIANTS.map { it.label } +
            TranslationBenchmark.Direction.entries.map { it.label } +
            TranslationBenchmark.FLEURS_COUNTS.map { "$it" } + "All sets" + "Lookup sentences only"
        for (chip in chips) compose.onNodeWithText(chip).assertIsNotEnabled()
    }

    @Test
    fun onlyTheLookupSentencesRunFromEnglishToJapaneseWithoutFleurs() {
        val actions = TranslationBenchmarkActions({}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {})
        val settings = TranslationBenchmarkSettings(directions = setOf(Direction.JA_EN), lookupOnly = true)
        compose.setContent {
            MaterialTheme { TranslationBenchmarkDialog(TranslationBenchmarkState(settings = settings), actions) {} }
        }
        compose.onNodeWithText("Lookup sentences only").assertIsSelected()
        compose.onNodeWithText("en→ja").assertIsSelected().assertIsNotEnabled()
        compose.onNodeWithText("ja→en").assertIsNotSelected().assertIsNotEnabled()
        compose.onNodeWithText("100").assertIsNotEnabled()
        for (choice in listOf("ML Kit", "ElanMT-BT", "Run")) compose.onNodeWithText(choice).assertIsEnabled()
    }

    /** In landscape the dialog once ended at a heading, so the choices under it went unseen. */
    @Test
    @Config(qualifiers = "w960dp-h500dp-land")
    fun theTranslationDialogSaysThatThereIsMoreBelow() {
        val actions = TranslationBenchmarkActions({}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {})
        compose.setContent { MaterialTheme { TranslationBenchmarkDialog(TranslationBenchmarkState(), actions) {} } }
        compose.onNodeWithText("Run").assertIsNotDisplayed()
        repeat(10) {
            if (compose.onAllNodesWithText("▼ More below").fetchSemanticsNodes().isNotEmpty()) {
                compose.onNodeWithText("▼ More below").assertIsDisplayed().performClick()
                compose.waitForIdle()
            }
        }
        compose.onNodeWithText("▼ More below").assertDoesNotExist()
        compose.onNodeWithText("Run").assertIsDisplayed()
    }

    @Test
    fun aTranslationModelsStateIsInWords() {
        val actions = TranslationBenchmarkActions({}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {})
        val missing = mapOf(
            TranslationModel.ELAN_JA_EN to listOf("config.json"),
            TranslationModel.M2M100 to TranslationModel.M2M100.files.map { it.name },
        )
        compose.setContent {
            MaterialTheme { TranslationBenchmarkDialog(TranslationBenchmarkState(missing = missing), actions) {} }
        }
        compose.onNodeWithText("${TranslationModel.ELAN_EN_JA.label}: ready ✓").assertExists()
        compose.onNodeWithText("${TranslationModel.ELAN_JA_EN.label}: missing config.json").assertExists()
        compose.onNodeWithText("${TranslationModel.M2M100.label}: not loaded").assertExists()
    }

    /** It left the lookups and Settings (#93), so a copy downloaded for them can only be deleted here. */
    @Test
    fun aDownloadedCatTranslateCanBeDeleted() {
        var deleted = 0
        val missing = TranslationModel.entries.associateWith { model -> model.files.map { it.name } }
        val state = TranslationBenchmarkState(missing = missing, catReady = true)
        val actions =
            TranslationBenchmarkActions({}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, onDeleteCat = { deleted++ })
        compose.setContent {
            MaterialTheme { TranslationBenchmarkDialog(state, actions) {} }
        }
        compose.onNodeWithText("Delete").performScrollTo().performClick()
        assertEquals(1, deleted)
    }
}
