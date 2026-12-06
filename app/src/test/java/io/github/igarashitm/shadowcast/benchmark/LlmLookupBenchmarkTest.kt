package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.ai.LoadedLlm
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmLookupBenchmarkTest {
    private val items = LlmLookupBenchmark.parse(File("src/test/resources/llm-benchmark/llm-lookups.json").readText())

    @Test
    fun theSetHasTwentyEnglishTenJapaneseAndSixEnglishInJapaneseLookups() {
        assertEquals(20, items.count { it.group == "en" })
        assertEquals(10, items.count { it.group == "ja" })
        assertEquals(6, items.count { it.group == "en-ja" })
        assertTrue(items.filter { it.answer != null }.all { it.compareContext && it.leaks.isNotEmpty() })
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
                "load 3200 ms · first token median 900 ms · total median 4900 ms · generation median 10.0 tokens/s · " +
                    "peak RSS 900 MB · 1 of 2 answered",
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

    @Test
    fun geminiNanosSpeedIsInCharactersAndModelsCompareItemByItem() {
        val local = LlmLookupBenchmark.Answer(items[0], 900, 41, 4_000, "Meaning: to learn by practice.")
        val gemini = LlmLookupBenchmark.Answer(items[0], 300, 3, 1_000, "Meaning: to grasp it.", countsTokens = false)
        assertNull(gemini.tokensPerSecond)
        assertEquals(21.0, gemini.charsPerSecond ?: 0.0, 1e-9)
        assertEquals("21.0 chars/s", gemini.speed)
        assertEquals(1_300L, gemini.totalMs)
        val text = LlmLookupBenchmark.formatComparison(
            listOf(
                LlmLookupBenchmark.Run("Gemma 4 E2B", "LiteRT-LM, CPU", 3_000, null, listOf(local)),
                LlmLookupBenchmark.Run("Gemini Nano (Prompt API)", "AICore", null, null, listOf(gemini)),
                LlmLookupBenchmark.Run("Qwen", "LiteRT-LM, CPU", null, null, emptyList(), error = "couldn't load"),
            ),
            "device",
        )
        assertTrue(text, text.startsWith("LLM lookup benchmark: Gemma 4 E2B vs Gemini Nano (Prompt API) vs Qwen"))
        assertTrue(text, text.contains("Gemini Nano (Prompt API) (AICore): load - · first token median 300 ms"))
        val item = text.substringAfter("== en-01")
        val order =
            listOf(
                "-- Gemma 4 E2B: first token 900 ms, total 4900 ms, 10.0 tokens/s",
                "-- Gemini Nano (Prompt API): first token 300 ms, total 1300 ms, 21.0 chars/s",
                "-- Qwen: not run (couldn't load)",
            )
        assertTrue(text, order.all { it in item })
        assertTrue(
            "side by side, in the runs' order",
            order.map { item.indexOf(it) }.zipWithNext().all { (a, b) ->
                a <
                    b
            },
        )
    }

    @Test
    fun japaneseCasesAreAskedDirectlyWithoutContextAndTranslated() {
        val cake = items.first { it.id == "enja-01" }
        val questions = LlmLookupBenchmark.questions(cake)
        assertEquals(
            listOf(
                "enja-01/ja",
                "enja-01/ja/no-context",
                "enja-01/ja-translated",
                "enja-01/ja-self-translated",
                "enja-01/ja-sense",
                "enja-01/ja-self-translated/context-1-1",
                "enja-01/ja-self-translated/context-2-1",
                "enja-01/ja-self-translated/context-1-1/meaning-one-to-three",
            ),
            questions.map { it.id },
        )
        assertEquals("English answer translated to Japanese by the model, with the sentence", questions[3].label)
        val selfAsked = LlmLookupBenchmark.prompt(questions[3])
        assertTrue(selfAsked, !selfAsked.contains("Write the explanations in"))
        assertEquals("answered in Japanese, without the sentence", questions[1].label)
        assertEquals("English answer translated to Japanese on the device, with the sentence", questions[2].label)
        assertEquals(
            listOf("en-01", "en-01/context-1-1", "en-01/context-2-1", "en-01/context-1-1/meaning-one-to-three"),
            LlmLookupBenchmark.questions(items[0]).map { it.id },
        )
        assertNull(LlmLookupBenchmark.questions(items[0]).first().label)

        val direct = LlmLookupBenchmark.prompt(questions[0])
        assertTrue(direct, direct.contains("dessert"))
        assertTrue(direct, direct.contains("Write the explanations in Japanese"))
        val bare = LlmLookupBenchmark.prompt(questions[1])
        assertTrue(bare, bare.contains("as it is used in this passage:\n\"piece of cake\""))
        assertTrue(bare, !bare.contains("dessert"))
        val translated = LlmLookupBenchmark.prompt(questions[2])
        assertTrue(translated, !translated.contains("Write the explanations in"))
    }

    @Test
    fun aTranslatedAnswerKeepsTheExampleAndIsTimedApart() = runBlocking {
        var clock = 0L
        val llm = object : LoadedLlm {
            override fun answer(prompt: String): Flow<String> = flow {
                clock += 500
                emit("Meaning: very easy.\nNuance: casual idiom.\nExample: The test was a piece of cake.")
                clock += 100
            }

            override fun close() = Unit
        }
        val question = LlmLookupBenchmark.questions(items.first { it.id == "enja-01" })[2]
        val answer = LlmLookupBenchmark.ask(llm, question, translate = { text, target ->
            clock += 50
            "[$target] $text"
        }) { clock }
        assertEquals(
            "意味：[ja] very easy.\nニュアンス：[ja] casual idiom.\n" +
                "例文：The test was a piece of cake.（[ja] The test was a piece of cake.）",
            answer.text,
        )
        assertEquals(150L, answer.translationMs)
        assertTrue(answer.english.orEmpty().startsWith("Meaning: very easy."))
        assertEquals(500L, answer.firstTokenMs)

        val untranslated = LlmLookupBenchmark.ask(llm, question)
        assertEquals("No device translation here", untranslated.error)
    }

    @Test
    fun aSelfTranslatedAnswerIsTheModelsOwnTranslationTimedApart() = runBlocking {
        var clock = 0L
        val prompts = mutableListOf<String>()
        val llm = object : LoadedLlm {
            override fun answer(prompt: String): Flow<String> = flow {
                prompts += prompt
                clock += 500
                if (prompts.size == 1) {
                    emit("Sure!\nMeaning: very easy.\nNuance: casual idiom.\nExample: The test was a piece of cake.")
                } else {
                    emit("Meaning: とても簡単。\nNuance: くだけた慣用句。\nExample: The test was a piece of cake.")
                }
                clock += 100
            }

            override fun close() = Unit
        }
        val question = LlmLookupBenchmark.questions(items.first { it.id == "enja-01" }).single {
            it.selfTranslated &&
                !it.compares
        }
        val answer = LlmLookupBenchmark.ask(llm, question) { clock }

        assertTrue(answer.text, answer.text.startsWith("Meaning: とても簡単。"))
        assertTrue(answer.english.orEmpty().startsWith("Sure!"))
        assertEquals("the model's translation alone", 600L, answer.translationMs)
        assertEquals(500L, answer.firstTokenMs)
        assertTrue(
            "its own fields, without the preamble",
            prompts[1].contains("Meaning: very easy.") && !prompts[1].contains("Sure!"),
        )
        assertEquals(true, LlmLookupBenchmark.inAskedLanguage(answer))
        val report = LlmLookupBenchmark.format(
            LlmLookupBenchmark.Run("Qwen", "LiteRT-LM", 1, null, listOf(answer)),
            "device",
        )
        assertTrue(report, report.contains("Translated by the model in 600 ms from:"))
    }

    @Test
    fun theSensePickQuestionIsScoredAgainstTheRightSense() {
        val run = items.first { it.id == "enja-06" }
        assertEquals(2, run.sense)
        val question = LlmLookupBenchmark.questions(run).single { it.pickSense }
        val prompt = LlmLookupBenchmark.prompt(question)
        assertTrue(prompt, prompt.contains("2. to manage or operate a business or organization"))
        assertTrue(prompt, prompt.contains("Sense: <the number of the sense that fits, or none>"))

        val right = LlmLookupBenchmark.Answer(
            run,
            300,
            12,
            900,
            "Sense: 2\nReason: She owns a bakery.",
            question = question,
        )
        val wrong = right.copy(text = "Sense: 1\nReason: Running.")
        assertEquals(true, LlmLookupBenchmark.pickedRight(right))
        assertEquals(false, LlmLookupBenchmark.pickedRight(wrong))
        assertEquals("answers in English on purpose", null, LlmLookupBenchmark.inAskedLanguage(right))
        val report = LlmLookupBenchmark.format(
            LlmLookupBenchmark.Run("Gemma", "LiteRT-LM", 1, null, listOf(right, wrong)),
            "device",
        )
        assertTrue(report, report.contains("Picked sense 2, expected sense 2: right"))
        assertTrue(report, report.contains("Picked sense 1, expected sense 2: wrong"))
        assertTrue(report, report.contains("senses picked right 1 of 2"))
    }

    @Test
    fun theContextAndMeaningLengthComparisonsDifferOnlyInWhatTheyCompare() {
        val cake = items.first { it.id == "enja-01" }
        val (around, before, longer) = LlmLookupBenchmark.questions(cake).filter { it.compares }
        assertEquals(
            cake.before.last() + " " + cake.sentence + " " + cake.after.first(),
            LlmLookupBenchmark.passage(around),
        )
        assertEquals(
            cake.before.takeLast(2).joinToString(" ") + " " + cake.sentence + " " + cake.after.first(),
            LlmLookupBenchmark.passage(before),
        )
        val app = LlmLookupBenchmark.prompt(around)
        assertTrue(app, app.contains("in one or two plain English sentences>"))
        assertFalse("no example across languages", app.contains("Example:"))
        val long = LlmLookupBenchmark.prompt(longer)
        assertEquals(app.replace("one or two", "one to three"), long)
        assertEquals(
            "English answer translated to Japanese by the model, with one phrase before and after (as the app), " +
                "Meaning in one to three sentences",
            longer.label,
        )
    }

    @Test
    fun aComparisonReportsLengthsAndTimesIncludingTheTranslation() = runBlocking {
        var clock = 0L
        val prompts = mutableListOf<String>()
        val llm = object : LoadedLlm {
            override fun answer(prompt: String): Flow<String> = flow {
                prompts += prompt
                clock += 400
                if (prompts.size == 1) {
                    emit("Meaning: Very easy. Simple to do.\n")
                    emit("Nuance: casual idiom.")
                } else {
                    emit("Meaning: とても簡単。\nNuance: くだけた。")
                }
                clock += 200
            }

            override fun close() = Unit
        }
        val question = LlmLookupBenchmark.questions(items.first { it.id == "enja-01" }).first { it.compares }
        val answer = LlmLookupBenchmark.ask(llm, question) { clock }
        val report = LlmLookupBenchmark.format(
            LlmLookupBenchmark.Run("Qwen", "LiteRT-LM", 1, null, listOf(answer)),
            "device",
        )
        assertTrue(report, report.contains("Prompt ${LlmLookupBenchmark.prompt(question).length} chars"))
        assertTrue(report, report.contains("Meaning 24 chars, 2 sentences; translated 6 chars, 1 sentences"))
        assertTrue(
            report,
            report.contains("Output 2 tokens + translation 1 tokens in 600 ms; first token 400 ms; total 1200 ms"),
        )
    }

    @Test
    fun sentenceWordsInTheMeaningAreReportedWithTheFieldsToJudge() {
        val cake = items.first { it.id == "enja-01" }
        val question = LlmLookupBenchmark.Question(cake, "ja")
        val leaky = LlmLookupBenchmark.Answer(
            cake,
            900,
            40,
            4_000,
            "意味：デザートのように簡単なこと。\nニュアンス：口語。\n例文：It's a piece of cake, not a sick day.",
            question = question,
        )
        assertEquals(listOf("デザート"), LlmLookupBenchmark.leaks(leaky))
        val clean = leaky.copy(text = "意味：とても簡単なこと。\n例文：The exam was a piece of cake.")
        assertEquals(emptyList<String>(), LlmLookupBenchmark.leaks(clean))

        val text = LlmLookupBenchmark.formatComparison(
            listOf(
                LlmLookupBenchmark.Run("Gemma 4 E2B", "LiteRT-LM, CPU", 3_000, null, listOf(leaky)),
                LlmLookupBenchmark.Run("Qwen3.5 0.8B", "LiteRT-LM, CPU", 2_000, null, listOf(clean)),
            ),
            "device",
        )
        assertTrue(
            text,
            text.contains("   Verdict for Japanese explanations: [ ] usable · [ ] borderline · [ ] not usable"),
        )
        assertTrue(text, text.contains("== enja-01/ja \"piece of cake\"\n   (answered in Japanese, with the sentence)"))
        assertTrue(text, text.contains("   Sentence words in the meaning: デザート"))
        assertTrue(text, text.contains("   Sentence words in the meaning: none"))
        assertTrue(
            text,
            text.contains("   Judge: meaning [ ] right · example [ ] keeps the meaning · language [ ] natural"),
        )
    }

    @Test
    fun anAnswerInTheWrongLanguageIsFlagged() {
        val cake = items.first { it.id == "enja-01" }
        fun answer(text: String) =
            LlmLookupBenchmark.Answer(cake, 900, 40, 4_000, text, question = LlmLookupBenchmark.Question(cake, "ja"))
        assertEquals(true, LlmLookupBenchmark.inAskedLanguage(answer("意味：とても簡単なこと。")))
        assertEquals(false, LlmLookupBenchmark.inAskedLanguage(answer("Meaning: 形容任务非常简单。")))
        assertEquals(false, LlmLookupBenchmark.inAskedLanguage(answer("Meaning: very easy.\n例文：ケーキ")))
        assertNull(LlmLookupBenchmark.inAskedLanguage(LlmLookupBenchmark.Answer(items[0], 1, 1, 1, "Meaning: x")))
        val text = LlmLookupBenchmark.format(
            LlmLookupBenchmark.Run("Qwen", "LiteRT-LM, CPU", 1, null, listOf(answer("Meaning: 形容任务非常简单。"))),
            "device",
        )
        assertTrue(text, text.contains("   Not in Japanese: the meaning has no kana"))
    }
}
