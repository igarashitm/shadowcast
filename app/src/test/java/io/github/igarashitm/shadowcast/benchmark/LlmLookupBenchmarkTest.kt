package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.ai.LoadedLlm
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmLookupBenchmarkTest {
    private val items = LlmLookupBenchmark.parse(File("src/test/resources/llm-benchmark/llm-lookups.json").readText())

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

    @Test
    fun askTimesTheFirstPieceAndTheRest() = runBlocking {
        var clock = 0L
        val llm = object : LoadedLlm {
            override fun answer(prompt: String): Flow<String> = flow {
                clock += 800
                for (piece in listOf("Meaning", ":", " to", " learn")) {
                    emit(piece)
                    clock += 100
                }
            }

            override fun close() = Unit
        }
        val answer = LlmLookupBenchmark.ask(llm, items[0]) { clock }
        assertEquals(800L, answer.firstTokenMs)
        assertEquals(4, answer.tokens)
        assertEquals(400L, answer.generationMs)
        assertEquals("Meaning: to learn", answer.text)
        assertEquals(7.5, answer.tokensPerSecond ?: 0.0, 1e-9)
    }

    @Test
    fun aFailedAnswerKeepsWhatCameBefore() = runBlocking {
        val llm = object : LoadedLlm {
            override fun answer(prompt: String): Flow<String> = flow {
                emit("Half")
                error("out of memory")
            }

            override fun close() = Unit
        }
        val answer = LlmLookupBenchmark.ask(llm, items[0])
        assertEquals("out of memory", answer.error)
        assertEquals("Half", answer.text)
        val empty = object : LoadedLlm {
            override fun answer(prompt: String): Flow<String> = flowOf()

            override fun close() = Unit
        }
        assertNull(LlmLookupBenchmark.ask(empty, items[0]).firstTokenMs)
    }

    @Test
    fun theCatalogueIsPinned() {
        for (model in LlmModels.ALL) {
            assertTrue(model.id, Regex("[0-9a-f]{40}").matches(model.revision))
            assertTrue(model.id, Regex("[0-9a-f]{64}").matches(model.sha256))
            assertTrue(
                model.url,
                model.url.startsWith("https://huggingface.co/${model.repo}/resolve/${model.revision}/"),
            )
            assertEquals("Apache-2.0", model.licence)
        }
        assertEquals("486 MB, Apache-2.0", LlmModels.of("qwen3.5-0.8b")?.summary)
    }
}
