package io.github.igarashitm.shadowcast.benchmark

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmLookupBenchmarkTest {
    private val items = LlmLookupBenchmark.parse(File("src/test/resources/llm-benchmark/lookups.json").readText())

    @Test
    fun theSetHasTwentyEnglishAndTenJapaneseLookups() {
        assertEquals(20, items.count { it.language == "en" })
        assertEquals(10, items.count { it.language == "ja" })
        assertEquals(items.size, items.map { it.id }.toSet().size)
        assertTrue(items.all { it.senses.isNotEmpty() && it.sentence.isNotBlank() })
    }

    @Test
    fun promptsAreTheAppsGroundedLookupPrompt() {
        val prompt = LlmLookupBenchmark.prompt(items.first { it.id == "en-04" })
        assertTrue(prompt, prompt.contains("Explain the expression \"pick up\""))
        assertTrue(prompt, prompt.contains("4. to improve or increase"))
        assertTrue(prompt, prompt.contains("Which sense fits this passage?"))
        val japanese = LlmLookupBenchmark.prompt(items.first { it.id == "ja-03" })
        assertTrue(japanese, japanese.contains("Explain the Japanese expression \"かける\""))
    }

    @Test
    fun theReportGivesSpeedsAndAnswersSideBySide() {
        val a = LlmLookupBenchmark.Answer(items[0], 900, 41, 4_000, "Meaning: to learn by practice.")
        val b = LlmLookupBenchmark.Answer(items[1], null, 0, 0, "", error = "out of memory")
        assertEquals(10.0, a.tokensPerSecond ?: 0.0, 1e-9)
        assertNull(b.tokensPerSecond)
        val text = LlmLookupBenchmark.format(
            LlmLookupBenchmark.Run(
                "Qwen2.5 1.5B Q4_K_M",
                "llama.cpp",
                3_200,
                900L * 1024 * 1024,
                listOf(a, b),
            ),
            "device",
        )
        assertTrue(text, text.startsWith("LLM lookup benchmark: Qwen2.5 1.5B Q4_K_M (llama.cpp)"))
        assertTrue(
            text,
            text.contains(
                "load 3200 ms · first token median 900 ms · generation median 10.0 tokens/s · peak RSS 900 MB · 1 of 2 answered",
            ),
        )
        assertTrue(text, text.contains("== en-01 \"get the hang of\": first token 900 ms, 41 tokens, 10.0 tokens/s"))
        assertTrue(text, text.contains("   Failed: out of memory"))
    }
}
