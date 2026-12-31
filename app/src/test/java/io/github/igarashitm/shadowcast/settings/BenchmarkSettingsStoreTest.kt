package io.github.igarashitm.shadowcast.settings

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkSettings
import io.github.igarashitm.shadowcast.benchmark.LlmBenchmarkSettings
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Direction
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmarkSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BenchmarkSettingsStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = context.getSharedPreferences("benchmarks", Context.MODE_PRIVATE)

    /** A new store each time, as after a restart. */
    private val store get() = BenchmarkSettingsStore(context)

    @Test
    fun startsWithTheDefaults() {
        assertEquals(AsrBenchmarkSettings(), store.asr)
        assertEquals(LlmBenchmarkSettings(), store.llm)
        assertEquals(TranslationBenchmarkSettings(), store.translation)
    }

    @Test
    fun everyChoiceSurvivesARestart() {
        val asr =
            AsrBenchmarkSettings(AsrModels.ALL.last().id, "episode", 20, 10, 650, mlKit = false, mlKitAdvanced = true)
        store.asr = asr
        assertEquals(asr, store.asr)

        val llm = LlmBenchmarkSettings(selected = setOf(LlmBenchmarkSettings.GEMINI_ID), gpu = true, language = "en-ja")
        store.llm = llm
        assertEquals(llm, store.llm)
        store.llm = llm.copy(language = null)
        assertEquals(null, store.llm.language)

        val translation = TranslationBenchmarkSettings(
            setOf(TranslationBenchmark.VARIANTS[1]),
            setOf(Direction.JA_EN),
            TranslationBenchmark.FLEURS_COUNTS.last(),
            lookupOnly = true,
        )
        store.translation = translation
        assertEquals(translation, store.translation)
    }

    @Test
    fun mlKitOnlyIsNotTheDefaultModel() {
        store.asr = AsrBenchmarkSettings(modelId = null)
        assertEquals(null, store.asr.modelId)
    }

    @Test
    fun whatTheAppNoLongerOffersFallsBackToTheDefault() {
        prefs.edit {
            putString("asrModel", "moonshine-tiny-en")
            putInt("asrMinutes", 7)
            putInt("asrStart", 7)
            putInt("asrClips", 7)
            putString("llmModel", "qwen3-0.6b")
            putStringSet("llmSelected", setOf("qwen3-0.6b"))
            putString("llmLanguage", "xx")
            putStringSet("translationVariants", setOf("gone"))
            putStringSet("translationDirections", setOf("gone"))
            putInt("translationFleurs", 7)
        }
        startsWithTheDefaults()
    }
}
