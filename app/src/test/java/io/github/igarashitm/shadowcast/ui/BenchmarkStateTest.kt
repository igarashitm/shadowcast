package io.github.igarashitm.shadowcast.ui

import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkSettings
import io.github.igarashitm.shadowcast.benchmark.BenchmarkSource
import io.github.igarashitm.shadowcast.benchmark.LlmBenchmarkSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkStateTest {
    @Test
    fun aNewRunLeavesNothingOfTheOldOne() {
        val state = BenchmarkState(
            settings = AsrBenchmarkSettings(minutes = 20),
            report = "first 5 min",
            draftEngines = listOf("ML Kit Basic"),
        ).started("20 min from 10:00")
        assertNull(state.report)
        assertEquals(emptyList<String>(), state.draftEngines)
        assertEquals("20 min from 10:00", state.running)
        assertEquals("the settings stay", 20, state.settings.minutes)
    }

    @Test
    fun anAsrRunNeedsAudioThatIsThereAndAnEngine() {
        val sources = listOf(BenchmarkSource("e", "Some episode", hasReference = false))
        val advancedOnly = AsrBenchmarkSettings(null, "e", mlKit = false, mlKitAdvanced = true)
        assertTrue(BenchmarkState(sources = sources, settings = AsrBenchmarkSettings(sourceId = "e")).canRun)
        assertFalse(BenchmarkState(sources = sources, settings = AsrBenchmarkSettings(sourceId = "gone")).canRun)
        assertFalse(BenchmarkState(sources = sources, settings = advancedOnly.copy(mlKitAdvanced = false)).canRun)
        assertFalse("not on this device", BenchmarkState(sources = sources, settings = advancedOnly).canRun)
        assertTrue(BenchmarkState(sources = sources, settings = advancedOnly, advancedLanguages = setOf("en")).canRun)
    }

    @Test
    fun anLlmRunNeedsItsModels() {
        val model = LlmModels.ALL.first()
        val gemini = LlmBenchmarkSettings(selected = setOf(LlmBenchmarkSettings.GEMINI_ID))
        assertTrue(LlmBenchmarkState(models = listOf(model to true)).canRun)
        assertFalse(LlmBenchmarkState(models = listOf(model to false)).canRun)
        assertFalse(LlmBenchmarkState(settings = gemini).canRun)
        assertTrue(LlmBenchmarkState(settings = gemini, geminiAvailable = true).canRun)
        assertFalse(LlmBenchmarkState(settings = gemini.copy(selected = emptySet()), geminiAvailable = true).canRun)
    }
}
