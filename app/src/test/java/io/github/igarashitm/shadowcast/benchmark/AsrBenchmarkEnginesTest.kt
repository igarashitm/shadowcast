package io.github.igarashitm.shadowcast.benchmark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AsrBenchmarkEnginesTest {
    @Test
    fun mlKitRunsAreLabelledByModeAndLocale() {
        assertEquals("ML Kit Basic", AsrBenchmarkRunner.mlKitName(advanced = false, language = "en"))
        assertEquals("ML Kit Advanced (Gemini Nano)", AsrBenchmarkRunner.mlKitName(advanced = true, language = "en"))
        assertEquals("ML Kit Basic (ja-JP)", AsrBenchmarkRunner.mlKitName(advanced = false, language = "ja"))
        assertEquals(
            "ML Kit Advanced (Gemini Nano) (ja-JP)",
            AsrBenchmarkRunner.mlKitName(advanced = true, language = "ja"),
        )
        assertNotEquals(
            "Basic and Advanced never share a label in one report",
            AsrBenchmarkRunner.mlKitName(false, "ja"),
            AsrBenchmarkRunner.mlKitName(true, "ja"),
        )
    }
}
