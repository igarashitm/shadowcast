package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.debug.RecordingLogger
import io.github.igarashitm.shadowcast.dictionary.DictionaryEntry
import io.github.igarashitm.shadowcast.dictionary.DictionaryHit
import io.github.igarashitm.shadowcast.dictionary.Pronunciation
import io.github.igarashitm.shadowcast.dictionary.Sense
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookupEngineTest {
    private class FakeModel(
        val availability: LanguageModel.Availability = LanguageModel.Availability.AVAILABLE,
        val chunks: List<String> = listOf(
            "Meaning: to learn how to do something.\n",
            "Nuance: casual idiom.\nExample: You'll get the hang of it soon.",
        ),
        override val answerPath: AnswerPath = AnswerPath.ENGLISH_ML_KIT,
        /** What it answers when asked again, e.g. to translate its own answer; [chunks] when null. */
        val then: List<String>? = null,
        override val modelName: String? = null,
    ) : LanguageModel {
        val prompts = mutableListOf<String>()

        override suspend fun availability() = availability

        override suspend fun download(): String? = null

        override fun generate(prompt: String): Flow<String> {
            prompts += prompt
            val answer = if (prompts.size > 1) then ?: chunks else chunks
            return flowOf(*answer.toTypedArray())
        }
    }

    private class FakeTranslator(var ready: Boolean = true, val failDownload: Boolean = false) : Translator {
        val downloads = mutableListOf<String>()
        val pairs = mutableListOf<Pair<String, String>>()

        override suspend fun isReady(source: String, target: String) = ready

        override suspend fun download(source: String, target: String) {
            downloads += target
            if (failDownload) throw IOException("offline")
            ready = true
        }

        override suspend fun translate(text: String, source: String, target: String): String {
            pairs += source to target
            return "[$target] $text"
        }
    }

    private val log = RecordingLogger()

    private fun engine(model: FakeModel = FakeModel(), translator: Translator = FakeTranslator()) =
        LookupEngine(Explainer(model, ModelGate(), log, clock = { 0L }), translator, log)

    private fun request(answer: LookupLanguage, source: LookupLanguage = LookupLanguage.ENGLISH) =
        LookupRequest("get the hang of it", "You'll get the hang of it.", null, source, answer)

    /** The engine's updates without [LookupUpdate.Asking], which the explainer's tests cover. */
    private suspend fun lookUp(
        engine: LookupEngine,
        language: LookupLanguage,
        path: AnswerPath = AnswerPath.ENGLISH_ML_KIT,
    ) = engine.lookUp(request(language), path).toList().filterNot { it is LookupUpdate.Asking }

    private val LookupUpdate.Answer.lines: List<AnswerLine> get() = sections.lines

    private fun LookupUpdate.shown(): List<String> = (this as LookupUpdate.Answer).lines.map { line ->
        val text = line.text + line.support?.let { " ($it)" }.orEmpty()
        line.note?.toString() ?: line.label?.let { "$it: $text" } ?: text
    }

    @Test
    fun aSameLanguageExampleWithoutTheExpressionIsDropped() = runTest {
        val model = FakeModel(
            chunks = listOf(
                "Meaning: to learn how.\nNuance: casual idiom.\nExample: This idiom is about learning skills.",
            ),
        )
        val last = lookUp(engine(model), LookupLanguage.ENGLISH).last() as LookupUpdate.Answer
        assertTrue(last.shown().none { it.startsWith("Example") })
        assertTrue(log.lines.toString(), "I Dropped an example without the expression" in log.lines)
    }

    @Test
    fun aSameLanguageExampleWithTheExpressionShowsWhenComplete() = runTest {
        val model = FakeModel(
            chunks = listOf(
                "Meaning: to learn how.\nNuance: casual idiom.\n",
                "Example: I got the hang of it quickly.",
            ),
        )
        val formTable = object : DictionarySource {
            override suspend fun find(request: LookupRequest): DictionaryResult? = null

            override suspend fun lemmas(word: String, language: String) = if (word ==
                "got"
            ) {
                listOf("get")
            } else {
                emptyList()
            }
        }
        val engine =
            LookupEngine(
                Explainer(model, ModelGate(), log, clock = {
                    0L
                }),
                FakeTranslator(),
                log,
                dictionary = formTable,
            )
        val answers = lookUp(engine, LookupLanguage.ENGLISH).filterIsInstance<LookupUpdate.Answer>()
        assertTrue("not while streaming", answers.dropLast(1).none { a -> a.shown().any { it.startsWith("Example") } })
        assertTrue(
            answers.last().shown().toString(),
            "Example: I got the hang of it quickly." in answers.last().shown(),
        )
    }

    @Test
    fun englishStreamsAndFinishes() = runTest {
        val updates = lookUp(engine(), LookupLanguage.ENGLISH)

        assertEquals(listOf("to learn how to do something."), updates.first().shown())
        val last = updates.last() as LookupUpdate.Answer
        assertTrue(last.done)
        assertEquals("You'll get the hang of it soon.", last.lines.last().text)
        assertTrue(last.lines.all { it.language == LookupLanguage.ENGLISH })
    }

    @Test
    fun japaneseShowsOnlyTheTranslatedMeaningWithoutALabel() = runTest {
        val last = lookUp(engine(), LookupLanguage.JAPANESE).last() as LookupUpdate.Answer

        assertEquals(
            listOf(
                "「[ja] get the hang of it」",
                "[ja] to learn how to do something.",
            ),
            last.shown(),
        )
        assertEquals(
            listOf(LookupLanguage.JAPANESE, LookupLanguage.JAPANESE),
            last.lines.map { it.language },
        )
        assertTrue("no example across languages", last.lines.none { it.label == "例文" })
        assertTrue(last.done)
    }

    @Test
    fun translatedAnswersFillInFieldByFieldWithoutShowingEnglish() = runTest {
        val model = FakeModel(
            chunks = listOf(
                "Meaning: to learn",
                " how to do something.\nNu",
                "ance: casual idiom.\n",
                "Example: You'll get the hang of it soon.",
            ),
        )
        val updates = lookUp(engine(model), LookupLanguage.JAPANESE)
        val answers = updates.filterIsInstance<LookupUpdate.Answer>()

        for (answer in answers) {
            assertTrue(answer.shown().toString(), answer.lines.none { it.language == LookupLanguage.ENGLISH })
        }
        assertEquals(
            listOf(
                listOf("「[ja] get the hang of it」", "[ja] to learn how to do something."),
            ),
            answers.dropLast(1).map { it.shown() },
        )
        assertFalse(answers.dropLast(1).any { it.done })
        for (answer in answers) {
            val section = answer.sections.single() as AnswerSection.Explanation
            assertEquals(LookupSource.GeminiNano, section.source)
        }
        val expected = lookUp(engine(), LookupLanguage.JAPANESE).last()
        assertEquals(expected, answers.last())
        assertTrue("no example across languages", answers.last().lines.none { it.label == "例文" })
    }

    @Test
    fun theExampleKeepsItsLabelInTheLookupLanguage() = runTest {
        val request = LookupRequest("agua", "Bebo agua.", null, LookupLanguage.of("es"), LookupLanguage.of("es"))
        val model = FakeModel(chunks = listOf("Meaning: water.\nExample: Quiero agua."))
        val last = engine(model).lookUp(request).toList().last()
        assertEquals(listOf("[es] water.", "[es] Example: Quiero agua."), last.shown().takeLast(2))
    }

    @Test
    fun noLabelFlashesUpWhileAnAnswerStreams() = runTest {
        val answer = "Meaning: to learn how.\nNuance: casual,\nand friendly.\nExample: I will get the hang of it."
        val chunks = answer.map { it.toString() }
        val answers = lookUp(engine(FakeModel(chunks = chunks)), LookupLanguage.ENGLISH)
            .filterIsInstance<LookupUpdate.Answer>()
        for (shown in answers.dropLast(1).map { it.shown() }) {
            assertTrue(shown.toString(), "to learn how.".startsWith(shown.single()))
        }
        assertTrue("it streams", answers.size > 5)
        assertEquals(listOf("to learn how.", "Example: I will get the hang of it."), answers.last().shown())
    }

    @Test
    fun anAnswerWithoutFieldsIsShownAsWritten() = runTest {
        val model = FakeModel(chunks = listOf("Just some ", "text."))
        assertEquals(listOf("Just some text."), lookUp(engine(model), LookupLanguage.ENGLISH).last().shown())
        val translated = lookUp(engine(model), LookupLanguage.JAPANESE).last().shown()
        assertEquals(listOf("「[ja] get the hang of it」", "[ja] Just some text."), translated)
    }

    @Test
    fun firstUseDownloadsTheTranslationModel() = runTest {
        val translator = FakeTranslator(ready = false)
        val updates = lookUp(engine(translator = translator), LookupLanguage.JAPANESE)

        assertEquals(LookupUpdate.DownloadingTranslation(LookupLanguage.JAPANESE), updates.first())
        assertEquals(listOf("ja"), translator.downloads)
        assertTrue((updates.last() as LookupUpdate.Answer).done)
    }

    @Test
    fun failedModelDownloadIsExplained() = runTest {
        val model = FakeModel()
        val updates = lookUp(engine(model, FakeTranslator(ready = false, failDownload = true)), LookupLanguage.JAPANESE)

        assertEquals(
            LookupMessage.TranslationDownloadFailed(LookupLanguage.JAPANESE),
            (updates.last() as LookupUpdate.Unavailable).reason,
        )
        assertTrue(model.prompts.isEmpty())
    }

    @Test
    fun withoutGeminiNanoShowsATranslation() = runTest {
        val updates = lookUp(engine(FakeModel(LanguageModel.Availability.UNAVAILABLE)), LookupLanguage.JAPANESE)

        assertEquals(LookupUpdate.Limited(LookupMessage.GeminiUnavailable), updates.first())
        val none = updates.last() as LookupUpdate.NoEntry
        assertEquals("get the hang of it", none.expression)
        assertTrue("several words", none.multiWord)
        assertEquals("「[ja] get the hang of it」", none.translation[0].text)
        assertEquals("[ja] You'll get the hang of it.", none.translation[1].text)
        assertEquals("the indicator says why, not a note line", 2, none.translation.size)
    }

    @Test
    fun withoutGeminiNanoEnglishIsUnavailable() = runTest {
        val updates = lookUp(engine(FakeModel(LanguageModel.Availability.UNAVAILABLE)), LookupLanguage.ENGLISH)
        assertEquals(
            listOf(
                LookupUpdate.Limited(LookupMessage.GeminiUnavailable),
                LookupUpdate.NoEntry("get the hang of it", multiWord = true, translation = emptyList()),
            ),
            updates,
        )
    }

    /** An on-device model answering with [chunks], by default asked in the lookup language directly (#83). */
    private fun onDeviceEngine(
        chunks: List<String>,
        translator: Translator = FakeTranslator(),
        answerLanguage: AnswerLanguage = AnswerLanguage(),
        path: AnswerPath = AnswerPath.DIRECT,
        then: List<String>? = null,
    ): Pair<LookupEngine, FakeModel> {
        val local = FakeModel(chunks = chunks, answerPath = path, then = then)
        val explainer = Explainer(
            FakeModel(LanguageModel.Availability.UNAVAILABLE),
            ModelGate(),
            log,
            clock = { 0L },
            local = { local },
        )
        return LookupEngine(explainer, translator, log, answerLanguage) to local
    }

    private val japaneseAnswer = listOf(
        "Meaning: とても簡単なこと。\n",
        "Nuance: くだけた慣用句。\nExample: The test was a piece of cake.",
    )

    private val englishAnswer = listOf(
        "Meaning: something very easy.\n",
        "Nuance: casual idiom.\nExample: The test was a piece of cake.",
    )

    @Test
    fun anOnDeviceModelOnTheMlKitPathExplainsInEnglish() = runTest {
        val translator = FakeTranslator()
        val (engine, model) = onDeviceEngine(englishAnswer, translator, path = AnswerPath.ENGLISH_ML_KIT)
        val updates = engine.lookUp(request(LookupLanguage.JAPANESE)).toList()

        assertFalse(model.prompts.single().contains("Write the explanations in"))
        val shown = updates.filterIsInstance<LookupUpdate.Answer>().last().shown()
        assertTrue(shown.toString(), "[ja] something very easy." in shown)
        assertTrue(translator.pairs.all { it == ("en" to "ja") })
    }

    @Test
    fun aSelfTranslatingModelTranslatesItsOwnEnglishAnswer() = runTest {
        val translator = FakeTranslator()
        val (engine, model) = onDeviceEngine(
            englishAnswer,
            translator,
            path = AnswerPath.ENGLISH_SELF,
            then = listOf("Meaning: とても簡単なこと。\nNuance: くだけた慣用句。\nExample: The test was a piece of cake."),
        )
        val updates = engine.lookUp(request(LookupLanguage.JAPANESE)).toList()

        assertEquals(2, model.prompts.size)
        assertFalse("explained in English first", model.prompts[0].contains("Write the explanations in"))
        assertTrue(model.prompts[1].contains("into Japanese"))
        assertTrue("its own fields", model.prompts[1].contains("Meaning: something very easy."))
        val answers = updates.filterIsInstance<LookupUpdate.Answer>()
        assertTrue(
            "the English answer is never shown",
            answers.none { answer -> answer.shown().any { "something very easy" in it } },
        )
        assertEquals(
            listOf(
                "とても簡単なこと。",
            ),
            answers.last().shown(),
        )
    }

    @Test
    fun aSelfTranslationLeftInEnglishFallsBackToMlKit() = runTest {
        val translator = FakeTranslator()
        val (engine, _) = onDeviceEngine(
            englishAnswer,
            translator,
            path = AnswerPath.ENGLISH_SELF,
            then = englishAnswer,
        )
        val updates = engine.lookUp(request(LookupLanguage.JAPANESE)).toList()

        val shown = updates.filterIsInstance<LookupUpdate.Answer>().last().shown()
        assertTrue(shown.toString(), "[ja] something very easy." in shown)
        assertTrue(log.lines.toString(), log.lines.any { it.startsWith("I The model answered in") })
    }

    @Test
    fun geminiNanosOwnTranslationIsShownAndFallsBackToMlKitWhenLeftInEnglish() = runTest {
        val translated = FakeModel(chunks = englishAnswer, then = japaneseAnswer)
        val shown = lookUp(engine(translated), LookupLanguage.JAPANESE, AnswerPath.ENGLISH_SELF).last().shown()
        assertEquals(2, translated.prompts.size)
        assertTrue(shown.toString(), "とても簡単なこと。" in shown)

        val left = FakeModel(chunks = englishAnswer, then = englishAnswer)
        val fallback = lookUp(engine(left), LookupLanguage.JAPANESE, AnswerPath.ENGLISH_SELF).last().shown()
        assertTrue(fallback.toString(), "[ja] something very easy." in fallback)
    }

    @Test
    fun anOnDeviceModelIsAskedInTheLookupLanguageAndShownAsWritten() = runTest {
        val translator = FakeTranslator()
        val (engine, model) = onDeviceEngine(japaneseAnswer, translator)
        val updates = engine.lookUp(request(LookupLanguage.JAPANESE)).toList().filterNot {
            it is LookupUpdate.Asking || it is LookupUpdate.Limited
        }

        assertTrue(model.prompts.single().contains("Write the explanations in Japanese"))
        assertEquals(
            listOf(
                "とても簡単なこと。",
            ),
            updates.last().shown(),
        )
        val last = updates.last() as LookupUpdate.Answer
        assertEquals(
            listOf(LookupLanguage.JAPANESE),
            last.lines.map { it.language },
        )
        assertEquals("nothing is translated", emptyList<Pair<String, String>>(), translator.pairs)
        assertTrue(
            "nothing shows before the meaning is complete and checked",
            (updates.first() as LookupUpdate.Answer).lines.first().text == "とても簡単なこと。",
        )
    }

    @Test
    fun anAnswerWrittenTwiceIsShownOnceAndTheRepeatsLogged() = runTest {
        val (engine, _) = onDeviceEngine(
            listOf(
                "意味: とても簡単なこと。\nニュアンス: くだけた慣用句。\n例文: The test was a piece of cake.\n",
                "Meaning: とても簡単。\nNuance: くだけた。\n",
            ),
        )
        val updates = engine.lookUp(request(LookupLanguage.JAPANESE)).toList().filterIsInstance<LookupUpdate.Answer>()

        for (update in updates) {
            assertTrue(update.shown().toString(), update.shown().count { "とても簡単" in it } <= 1)
        }
        assertEquals(
            listOf(
                "とても簡単なこと。",
            ),
            updates.last().shown(),
        )
        assertTrue(
            log.lines.toString(),
            "I The model repeated fields; kept the first of each, dropped Meaning" in log.lines,
        )
    }

    @Test
    fun anOnDeviceAnswerInTheWrongLanguageIsTranslatedAndLogged() = runTest {
        val translator = FakeTranslator()
        val (engine, _) = onDeviceEngine(
            listOf("Meaning: something very easy.\nNuance: casual idiom.\nExample: The test was a piece of cake."),
            translator,
        )
        val last = engine.lookUp(request(LookupLanguage.JAPANESE)).toList().last() as LookupUpdate.Answer

        assertEquals(
            listOf(
                "「[ja] get the hang of it」",
                "[ja] something very easy.",
            ),
            last.shown(),
        )
        assertTrue(
            log.lines.toString(),
            "I The model answered in an unknown language, not Japanese; translating it from English" in log.lines,
        )
    }

    @Test
    fun anAnswerInChineseIsTranslatedFromChinese() = runTest {
        val translator = FakeTranslator()
        val (engine, _) = onDeviceEngine(listOf("Meaning: 非常容易的事情。\nNuance: 习语。"), translator)
        val last = engine.lookUp(request(LookupLanguage.JAPANESE)).toList().last() as LookupUpdate.Answer

        assertEquals("[ja] 非常容易的事情。", last.shown()[1])
        assertTrue(translator.pairs.toString(), "zh" to "ja" in translator.pairs)
    }

    @Test
    fun aWrongLanguageAnswerWithoutItsOwnTranslationModelSaysSo() = runTest {
        val translator = object : Translator by FakeTranslator() {
            override suspend fun isReady(source: String, target: String) = source != "zh"

            override suspend fun download(source: String, target: String) = throw IOException("offline")
        }
        val (engine, _) = onDeviceEngine(listOf("Meaning: 非常容易的事情。\nNuance: 习语。"), translator)
        val last = engine.lookUp(request(LookupLanguage.JAPANESE)).toList().last()

        assertEquals(
            LookupUpdate.Unavailable(LookupMessage.TranslationDownloadFailed(LookupLanguage.JAPANESE)),
            last,
        )
        assertTrue(log.lines.any { it.startsWith("W Translation models zh → ja failed to download") })
    }

    @Test
    fun latinLanguagesAreCheckedWithTheLanguageIdentifier() = runTest {
        val identified = AnswerLanguage { text -> listOf((if ("facile" in text) "fr" else "en") to 0.9f) }
        val request = request(LookupLanguage.ALL.first { it.code == "fr" })

        val french = onDeviceEngine(
            listOf("Meaning: une chose très facile.\nNuance: familier."),
            answerLanguage = identified,
        )
            .first.lookUp(request).toList().last() as LookupUpdate.Answer
        assertEquals("une chose très facile.", french.lines.first().text)

        val english = onDeviceEngine(
            listOf("Meaning: something very easy.\nNuance: casual."),
            answerLanguage = identified,
        )
            .first.lookUp(request).toList().last() as LookupUpdate.Answer
        assertEquals(
            "[fr] something very easy.",
            english.lines.first {
                it.language?.code == "fr" && "easy" in it.text
            }.text,
        )
    }

    @Test
    fun geminiNanoAnswersInEnglishOnTheMlKitPath() = runTest {
        val model = FakeModel()
        lookUp(engine(model), LookupLanguage.JAPANESE)

        assertTrue(model.prompts.single().contains("in one or two plain English sentences>"))
        assertFalse("no example across languages", model.prompts.single().contains("Example:"))
        assertFalse(model.prompts.single().contains("Write the explanations in"))
    }

    @Test
    fun theDirectPathStillFallsBackToATranslationWithoutAModel() = runTest {
        fun engine() = engine(FakeModel(LanguageModel.Availability.UNAVAILABLE))
        val direct = lookUp(engine(), LookupLanguage.JAPANESE, AnswerPath.DIRECT)
        assertEquals(lookUp(engine(), LookupLanguage.JAPANESE), direct)
        assertTrue(direct.toString(), (direct.last() as LookupUpdate.NoEntry).translation.isNotEmpty())
    }

    @Test
    fun geminiNanoAsksDirectlyWithTheSameCheck() = runTest {
        val model = FakeModel()
        val last = lookUp(engine(model), LookupLanguage.JAPANESE, AnswerPath.DIRECT).last() as LookupUpdate.Answer

        assertTrue(model.prompts.single().contains("Write the explanations in Japanese"))
        assertEquals("its English answer is translated", "[ja] to learn how to do something.", last.shown()[1])
    }

    @Test
    fun japaneseExpressionIsExplainedAsJapaneseAndAnsweredInJapanese() = runTest {
        val model = FakeModel(chunks = listOf("Meaning: a tributary.\nExample: 川の支流を歩いた。"))
        val translator = FakeTranslator()
        val request =
            LookupRequest("支流", "支流は本流に注ぐ川です。", "About rivers", LookupLanguage.JAPANESE, LookupLanguage.JAPANESE)
        val last = engine(model, translator).lookUp(request).toList().filterNot {
            it is LookupUpdate.Asking
        }.last() as LookupUpdate.Answer

        assertTrue(model.prompts.single().contains("Explain the Japanese expression \"支流\""))
        assertEquals(
            listOf(
                AnswerNote.NotValidated("ja").toString(),
                "[ja] a tributary.",
                "例文: 川の支流を歩いた。",
            ),
            last.shown(),
        )
        assertEquals(listOf(null, LookupLanguage.JAPANESE, LookupLanguage.JAPANESE), last.lines.map { it.language })
        assertNull("no translation of a sentence already in the lookup language", last.lines.last().support)
        assertEquals(listOf("en" to "ja"), translator.pairs)
    }

    @Test
    fun withoutGeminiNanoTranslatesFromTheExpressionsLanguage() = runTest {
        val translator = FakeTranslator()
        val request = LookupRequest("支流", "支流は本流に注ぐ。", null, LookupLanguage.JAPANESE, LookupLanguage.ENGLISH)
        val none = engine(FakeModel(LanguageModel.Availability.UNAVAILABLE), translator).lookUp(request)
            .toList().filterNot { it is LookupUpdate.Asking }.last() as LookupUpdate.NoEntry

        assertEquals("「[en] 支流」", none.translation[0].text)
        assertEquals("one word, no spaces", false, none.multiWord)
        assertEquals(listOf("ja" to "en", "ja" to "en"), translator.pairs)
    }

    @Test
    fun withoutGeminiNanoTheSameLanguageIsUnavailable() = runTest {
        val request = LookupRequest("支流", "支流は本流に注ぐ。", null, LookupLanguage.JAPANESE, LookupLanguage.JAPANESE)
        val updates = engine(FakeModel(LanguageModel.Availability.UNAVAILABLE)).lookUp(request).toList().filterNot {
            it is LookupUpdate.Asking
        }

        assertEquals(LookupUpdate.NoEntry("支流", multiWord = false, translation = emptyList()), updates.last())
    }

    @Test
    fun explanationsOfJapaneseAreMarkedAsPossiblyUnreliable() = runTest {
        val japanese = engine().lookUp(
            request(LookupLanguage.JAPANESE, source = LookupLanguage.JAPANESE),
        ).toList().filterNot {
            it is LookupUpdate.Asking
        }
        val last = japanese.last() as LookupUpdate.Answer
        assertEquals(AnswerNote.NotValidated("ja"), last.lines.first().note)
        assertNull(last.lines.first().language)
        val english = lookUp(engine(), LookupLanguage.ENGLISH).last() as LookupUpdate.Answer
        assertTrue(english.lines.none { it.text.startsWith("Gemini Nano isn't validated") })
    }

    private fun entry(glosses: LookupLanguage, gloss: String = "To begin to understand.") = DictionaryResult(
        DictionaryHit(
            "get the hang of",
            "get the hang of",
            listOf(
                DictionaryEntry(
                    "get the hang of",
                    null,
                    "verb",
                    listOf(Sense(gloss, listOf("You'll get the hang of it."), listOf("idiomatic"))),
                ),
            ),
        ),
        glosses,
        "From Wiktionary, by its contributors, CC BY-SA 4.0 and GFDL.",
        "English (Wiktionary)",
    )

    private fun dictionaryEngine(
        model: FakeModel,
        translator: Translator = FakeTranslator(),
        result: DictionaryResult?,
    ) = LookupEngine(Explainer(model, ModelGate(), log, clock = { 0L }), translator, log) { result }

    /** A synthetic en-ja entry with two senses, the second with an example. */
    private val bilingual = DictionaryResult(
        DictionaryHit(
            "piece of cake",
            "piece of cake",
            listOf(
                DictionaryEntry(
                    "piece of cake",
                    null,
                    "noun",
                    listOf(
                        Sense("〔a slice of cake〕ケーキ一切れ"),
                        Sense("〔simple or easy job〕お茶の子", listOf("The test was a piece of cake.")),
                    ),
                ),
            ),
        ),
        LookupLanguage.JAPANESE,
        "From Wiktionary, by its contributors, CC BY-SA 4.0 and GFDL.",
        "English → 日本語",
    )

    private fun cakeRequest(answer: LookupLanguage = LookupLanguage.JAPANESE) =
        LookupRequest("piece of cake", "The exam was a piece of cake.", null, LookupLanguage.ENGLISH, answer)

    @Test
    fun theModelPicksTheBilingualSenseInContextInsteadOfExplaining() = runTest {
        val model = FakeModel(chunks = listOf("Sense: 2\nReason: The exam was easy."))
        val engine = dictionaryEngine(model, result = bilingual)
        val updates = engine.lookUp(cakeRequest(), sensePick = SensePickSetting.ON).toList()

        assertTrue(model.prompts.single().contains("Which dictionary sense"))
        val last = updates.last() as LookupUpdate.Answer
        assertTrue(last.done)
        assertTrue("the dictionary first", last.sections.first() is AnswerSection.Dictionary)
        val inContext = last.sections[1] as AnswerSection.InContext
        assertEquals(LookupSource.GeminiNano, inContext.source)
        assertEquals(
            listOf("piece of cake · noun", "〔simple or easy job〕お茶の子", "“The test was a piece of cake.”"),
            inContext.lines.filter { it.note == null }.map { it.text },
        )
        assertTrue("no reason on the card", inContext.lines.none { it.note != null })
        assertTrue("no explanation", last.sections.none { it is AnswerSection.Explanation })
        assertTrue(log.lines.toString(), "I The model picked sense 2 of 2; reason: \"The exam was easy.\"" in log.lines)
    }

    /** "critical" as en-ja has it: two entries, so sense 3 is the second entry's first. */
    private val twoEntries = DictionaryResult(
        DictionaryHit(
            "critical",
            "critical",
            listOf(
                DictionaryEntry(
                    "critical",
                    null,
                    "adjective",
                    listOf(Sense("〔finding fault〕批判的な"), Sense("〔crucial〕重大な")),
                ),
                DictionaryEntry(
                    "critical",
                    null,
                    "adjective",
                    listOf(Sense("〔of a crisis〕危篤の", listOf("He is in critical condition."))),
                ),
            ),
        ),
        LookupLanguage.JAPANESE,
        "From Wiktionary, by its contributors, CC BY-SA 4.0 and GFDL.",
        "English → 日本語",
    )

    private fun criticalRequest() = LookupRequest(
        "critical",
        "The patient is in critical condition.",
        null,
        LookupLanguage.ENGLISH,
        LookupLanguage.JAPANESE,
    )

    @Test
    fun thePickOfSenseSixOfEightAcrossTwoEntriesStaysOnTheCard() = runTest {
        val glosses = listOf("批判的な", "重大な", "臨界の", "決定的な")
        val eight = DictionaryResult(
            DictionaryHit(
                "critical",
                "critical",
                listOf(
                    DictionaryEntry("critical", null, "adjective", glosses.map { Sense("〔a〕$it") }),
                    DictionaryEntry("critical", null, "adjective", glosses.map { Sense("〔b〕$it") }),
                ),
            ),
            LookupLanguage.JAPANESE,
            "From Wiktionary, by its contributors, CC BY-SA 4.0 and GFDL.",
            "English → 日本語",
        )
        val model = FakeModel(LanguageModel.Availability.UNAVAILABLE)
        val local = FakeModel(chunks = listOf("Sense: 6\nReason: Serious illness."))
        val explainer = Explainer(model, ModelGate(), log, clock = { 0L }, local = { local })
        val engine = LookupEngine(explainer, FakeTranslator(), log) { eight }
        val request = criticalRequest()
        val updates = LookupUpdates({ text, _ -> listOf(0 until text.length) })
        var stack = LookupStack.of(LookupCard(request, LookupStatus.Loading))
        engine.lookUp(request).collect { update -> stack = updates.change(request, update)(stack) }

        val status = stack.top.status as LookupStatus.Answer
        assertTrue(status.done)
        assertTrue("the dictionary first", status.sections.first() is AnswerSection.Dictionary)
        val inContext = status.sections[1] as AnswerSection.InContext
        assertEquals("〔b〕重大な", inContext.lines[1].text)
        assertEquals("numbered as the dictionary card numbers it", "2", inContext.lines[1].label)
        assertTrue(inContext.lines.none { it.note != null })
        assertTrue("nothing translated", log.lines.none { it.contains("Translating") })
        assertTrue("no asking card left", status.sections.none { it is AnswerSection.Explanation })
    }

    @Test
    fun aHitForOnlyTheFirstWordExplainsTheWholeSelection() = runTest {
        val model = FakeModel(chunks = englishAnswerChunks)
        val request = LookupRequest(
            "critical condition",
            "The patient is in critical condition.",
            null,
            LookupLanguage.ENGLISH,
            LookupLanguage.JAPANESE,
        )
        val updates = dictionaryEngine(model, result = twoEntries).lookUp(request).toList()

        assertFalse(model.prompts.single().contains("Which dictionary sense"))
        assertTrue(model.prompts.single().contains("\"critical condition\""))
        val last = updates.last() as LookupUpdate.Answer
        assertTrue("the first word's entry stays", last.sections.first() is AnswerSection.Dictionary)
        assertTrue(last.sections.any { it is AnswerSection.Explanation })
        assertTrue(
            log.lines.toString(),
            "I Dictionary entry covers only \"critical\"; explaining the whole selection instead" in log.lines,
        )
    }

    private fun wordEntry(word: String, gloss: String) = DictionaryResult(
        DictionaryHit(word, word, listOf(DictionaryEntry(word, null, "noun", listOf(Sense(gloss))))),
        LookupLanguage.ENGLISH,
        "From Wiktionary, by its contributors, CC BY-SA 4.0 and GFDL.",
        "English (Wiktionary)",
    )

    @Test
    fun aTwoWordSelectionsCardHasChipsAndSwitchesWithoutTheModel() = runTest {
        val entries = mapOf(
            "objective" to wordEntry("objective", "A goal."),
            "channeling" to wordEntry("channeling", "Directing."),
        )
        val model = FakeModel()
        val engine =
            LookupEngine(Explainer(model, ModelGate(), log, clock = { 0L }), FakeTranslator(), log) { request ->
                entries[request.expression] ?: entries[request.expression.split(" ").first()]
            }
        val request =
            LookupRequest(
                "objective channeling",
                "An objective channeling of effort.",
                null,
                LookupLanguage.ENGLISH,
                LookupLanguage.ENGLISH,
            )
        val first = engine.lookUp(request).toList().filterIsInstance<LookupUpdate.Answer>().first()
        val card = first.sections.first() as AnswerSection.Dictionary
        assertEquals(listOf("objective", "channeling"), card.chips.map { it.text })
        assertEquals("today's match first", 0, card.selected)

        val prompts = model.prompts.size
        val switched = engine.dictionaryCard(request, card.chips[1])
        assertEquals("channeling · noun", switched?.lines?.first()?.text)
        assertEquals("the model isn't asked again", prompts, model.prompts.size)
    }

    @Test
    fun theDebugSwitchExplainsInsteadOfPicking() = runTest {
        val model = FakeModel(chunks = englishAnswerChunks)
        val updates = dictionaryEngine(
            model,
            result = bilingual,
        ).lookUp(cakeRequest(), sensePick = SensePickSetting.OFF).toList()

        assertFalse(model.prompts.single().contains("Which dictionary sense"))
        assertTrue((updates.last() as LookupUpdate.Answer).sections.any { it is AnswerSection.Explanation })
        assertTrue(log.lines.toString(), "I Sense pick turned off in Debug; explaining instead" in log.lines)
    }

    @Test
    fun noSenseFittingFallsBackToTheExplanation() = runTest {
        val model = FakeModel(chunks = listOf("Sense: none\nReason: A bakery."), then = englishAnswerChunks)
        val updates = dictionaryEngine(
            model,
            result = bilingual,
        ).lookUp(cakeRequest(), sensePick = SensePickSetting.ON).toList()

        assertEquals(2, model.prompts.size)
        assertTrue(model.prompts[1].contains("Answer in exactly this format, briefly"))
        assertTrue((updates.last() as LookupUpdate.Answer).sections.any { it is AnswerSection.Explanation })
        assertTrue(log.lines.toString(), log.lines.any { it.startsWith("I The model picked no sense (none)") })
    }

    @Test
    fun anUnreadablePickFallsBackToo() = runTest {
        val model = FakeModel(chunks = listOf("Sense: 9"), then = englishAnswerChunks)
        dictionaryEngine(model, result = bilingual).lookUp(cakeRequest(), sensePick = SensePickSetting.ON).toList()
        assertEquals(2, model.prompts.size)
    }

    @Test
    fun sameLanguageLookupsAndTranslatedEntriesStillExplain() = runTest {
        val english = FakeModel()
        dictionaryEngine(
            english,
            result = entry(LookupLanguage.ENGLISH),
        ).lookUp(request(LookupLanguage.ENGLISH)).toList()
        assertFalse(english.prompts.single().contains("Which dictionary sense"))

        val translated = FakeModel()
        dictionaryEngine(
            translated,
            result = entry(LookupLanguage.ENGLISH),
        ).lookUp(request(LookupLanguage.JAPANESE)).toList()
        assertFalse(
            "an English pack translated into Japanese",
            translated.prompts.single().contains("Which dictionary sense"),
        )
    }

    private val englishAnswerChunks = listOf("Meaning: something very easy.\nNuance: casual.\nExample: It was easy.")

    @Test
    fun withoutGeminiNanoTheDictionaryAnswersInsteadOfUnavailable() = runTest {
        val engine =
            dictionaryEngine(FakeModel(LanguageModel.Availability.UNAVAILABLE), result = entry(LookupLanguage.ENGLISH))
        val updates = engine.lookUp(request(LookupLanguage.ENGLISH)).toList().filterNot { it is LookupUpdate.Asking }
        assertTrue(updates.none { it is LookupUpdate.Unavailable })
        val last = updates.last() as LookupUpdate.Answer
        assertTrue(last.done)
        assertEquals(
            listOf(
                "get the hang of · verb",
                "1: (idiomatic) To begin to understand.",
                "“You'll get the hang of it.”",
            ),
            last.shown(),
        )
        val dictionary = last.sections.single() as AnswerSection.Dictionary
        assertEquals("English (Wiktionary)", dictionary.pack)
        assertEquals(
            "the attribution is the card's footer",
            entry(LookupLanguage.ENGLISH).attribution,
            dictionary.attribution,
        )
    }

    @Test
    fun withGeminiNanoTheEntryStaysOnTopAndTheExplanationStreamsInUnderIt() = runTest {
        val updates = dictionaryEngine(
            FakeModel(),
            result = entry(LookupLanguage.ENGLISH),
        ).lookUp(request(LookupLanguage.ENGLISH)).toList().filterNot { it is LookupUpdate.Asking }
        assertEquals("get the hang of · verb", (updates.first() as LookupUpdate.Answer).shown().first())
        val last = updates.last() as LookupUpdate.Answer
        assertEquals("get the hang of · verb", last.shown().first())
        for (update in updates.filterIsInstance<LookupUpdate.Answer>()) {
            assertTrue(update.sections.first() is AnswerSection.Dictionary)
        }
        val (dictionary, explanation) = last.sections
        assertEquals(entry(LookupLanguage.ENGLISH).attribution, (dictionary as AnswerSection.Dictionary).attribution)
        assertEquals(LookupSource.GeminiNano, (explanation as AnswerSection.Explanation).source)
        assertEquals(
            listOf(
                "to learn how to do something.",
                "Example: You'll get the hang of it soon.",
            ),
            explanation.lines.map { line -> line.label?.let { "$it: ${line.text}" } ?: line.text },
        )
        assertTrue(dictionary.lines.none { it.label == "Meaning" })
        val shown = last.shown()
        assertTrue(
            shown.toString(),
            shown.indexOf("1: (idiomatic) To begin to understand.") <
                shown.indexOf("to learn how to do something."),
        )
    }

    @Test
    fun definitionsAreTranslatedIntoTheLookupLanguageWhenThePackIsntInIt() = runTest {
        val translator = FakeTranslator()
        val request = LookupRequest("行動", "行動を起こす。", null, LookupLanguage.JAPANESE, LookupLanguage.ENGLISH)
        val engine =
            dictionaryEngine(
                FakeModel(LanguageModel.Availability.UNAVAILABLE),
                translator,
                entry(LookupLanguage.JAPANESE, "あることを行うこと。"),
            )
        val last = engine.lookUp(request).toList().filterNot { it is LookupUpdate.Asking }.last() as LookupUpdate.Answer
        val sense = last.lines.first { it.label == "1" }
        assertEquals("(idiomatic) [en] あることを行うこと。", sense.text)
        assertEquals(LookupLanguage.ENGLISH, sense.language)
        assertTrue(last.shown().any { it.startsWith("「[en] 行動」") })
        val (dictionary, translation) = last.sections
        assertTrue(dictionary is AnswerSection.Dictionary)
        assertEquals(
            "without a model the translation is its own section under the entry",
            listOf("「[en] 行動」", "[en] 行動を起こす。"),
            (translation as AnswerSection.Translation).lines.map { it.text },
        )
    }

    @Test
    fun anEntryInTheLookupLanguageLeavesOutTheExpressionsTranslation() = runTest {
        val translator = FakeTranslator()
        val request = LookupRequest(
            "easy as pie",
            "The quiz was easy as pie.",
            null,
            LookupLanguage.ENGLISH,
            LookupLanguage.JAPANESE,
        )
        val engine = dictionaryEngine(
            FakeModel(LanguageModel.Availability.UNAVAILABLE),
            translator,
            entry(LookupLanguage.JAPANESE, "とても簡単。"),
        )
        val last = engine.lookUp(request).toList().filterNot { it is LookupUpdate.Asking }.last() as LookupUpdate.Answer
        assertEquals("(idiomatic) とても簡単。", last.lines.first { it.label == "1" }.text)
        val translation = last.sections.filterIsInstance<AnswerSection.Translation>().single()
        assertEquals(
            "the sentence is still translated, the expression isn't",
            listOf("[ja] The quiz was easy as pie."),
            translation.lines.map { it.text },
        )
    }

    @Test
    fun withoutAnEntryOrAModelTheCardSaysThereIsNoEntry() = runTest {
        val updates = dictionaryEngine(
            FakeModel(LanguageModel.Availability.UNAVAILABLE),
            result = null,
        ).lookUp(request(LookupLanguage.ENGLISH)).toList().filterNot { it is LookupUpdate.Asking }
        assertEquals(
            LookupUpdate.NoEntry("get the hang of it", multiWord = true, translation = emptyList()),
            updates.last(),
        )
    }

    @Test
    fun geminiNanoIsGroundedInTheDictionarysSenses() = runTest {
        val model = FakeModel()
        dictionaryEngine(
            model,
            result = entry(LookupLanguage.ENGLISH, "To begin to understand."),
        ).lookUp(request(LookupLanguage.ENGLISH)).toList().filterNot { it is LookupUpdate.Asking }
        assertTrue(
            model.prompts.single(),
            model.prompts.single().contains("A dictionary lists these senses:\n1. To begin to understand."),
        )
    }

    @Test
    fun entryHeadwordsShowTheirReadingInHiragana() = runTest {
        val japanese = DictionaryResult(
            DictionaryHit(
                "行動",
                "行動",
                listOf(DictionaryEntry("行動", "こうどう", "noun (common) (futsuumeishi)", listOf(Sense("action; conduct")))),
            ),
            LookupLanguage.ENGLISH,
            "JMdict",
        )
        val request = LookupRequest("行動", "行動を起こす。", null, LookupLanguage.JAPANESE, LookupLanguage.ENGLISH)
        val last = dictionaryEngine(
            FakeModel(LanguageModel.Availability.UNAVAILABLE),
            result = japanese,
        ).lookUp(request).toList().filterNot { it is LookupUpdate.Asking }.last()
        assertEquals("行動(こうどう) · noun (common) (futsuumeishi)", (last as LookupUpdate.Answer).shown().first())
        assertEquals("1: action; conduct", last.shown()[1])
        assertFalse(last.lines.first().common)
    }

    @Test
    fun commonWordsAndPronunciationsAreMarkedForTheSheet() = runTest {
        val entry = DictionaryEntry(
            "get",
            null,
            "verb",
            listOf(Sense("to obtain")),
            listOf(Pronunciation("/ɡɛt/", null, listOf("General-American"))),
            common = true,
        )
        val result = DictionaryResult(DictionaryHit("get", "get", listOf(entry)), LookupLanguage.ENGLISH, "Wiktionary")
        val last = dictionaryEngine(
            FakeModel(LanguageModel.Availability.UNAVAILABLE),
            result = result,
        ).lookUp(request(LookupLanguage.ENGLISH)).toList().filterNot {
            it is LookupUpdate.Asking
        }.last() as LookupUpdate.Answer
        assertEquals("get · verb", last.lines[0].text)
        assertTrue(last.lines[0].common)
        assertEquals(
            AnswerNote.Pronunciations(listOf(PronunciationItem("/ɡɛt/", null, listOf("US")))),
            last.lines[1].note,
        )
        assertNull(last.lines[1].language)
        assertEquals("", last.lines[1].text)
    }

    @Test
    fun aSelectionOfWordsCountsByTheTranscriptWhenItKnows() = runTest {
        val request =
            LookupRequest("行動する", "行動する。", null, LookupLanguage.JAPANESE, LookupLanguage.JAPANESE, wordCount = 2)
        val none = engine(FakeModel(LanguageModel.Availability.UNAVAILABLE)).lookUp(request).toList().filterNot {
            it is LookupUpdate.Asking
        }.last()
        assertEquals(LookupUpdate.NoEntry("行動する", multiWord = true, translation = emptyList()), none)
    }

    @Test
    fun aFailingDictionaryIsLoggedAndTheModelStillAnswers() = runTest {
        val engine = LookupEngine(Explainer(FakeModel(), ModelGate(), log, clock = { 0L }), FakeTranslator(), log) {
            throw IOException("pack unreadable")
        }
        val last = engine.lookUp(request(LookupLanguage.ENGLISH)).toList().last() as LookupUpdate.Answer

        assertTrue(last.done)
        assertTrue(last.sections.none { it is AnswerSection.Dictionary })
        assertEquals("You'll get the hang of it soon.", last.lines.last().text)
        assertTrue(log.lines.toString(), "W Dictionary lookup failed" in log.lines)
    }

    @Test
    fun anEntryStaysAsWrittenWhenItsTranslationModelsCantDownload() = runTest {
        val translator = FakeTranslator(ready = false, failDownload = true)
        val request = LookupRequest("行動", "行動を起こす。", null, LookupLanguage.JAPANESE, LookupLanguage.ENGLISH)
        val updates = dictionaryEngine(
            FakeModel(LanguageModel.Availability.UNAVAILABLE),
            translator,
            entry(LookupLanguage.JAPANESE, "あることを行うこと。"),
        ).lookUp(request).toList().filterNot { it is LookupUpdate.Asking }

        val last = updates.last() as LookupUpdate.Answer
        assertTrue(last.done)
        val sense = last.lines.first { it.label == "1" }
        assertEquals("(idiomatic) あることを行うこと。", sense.text)
        assertEquals("the definition keeps its own language", LookupLanguage.JAPANESE, sense.language)
        assertTrue("nothing was translated", translator.pairs.isEmpty())
        assertTrue(
            "no translation section without the models",
            last.sections.none { it is AnswerSection.Translation },
        )
        assertTrue(
            log.lines.toString(),
            log.lines.any { it.startsWith("W Translation models ja → en failed to download; showing the text") },
        )
    }

    private val chineseAnswer = listOf("Meaning: 非常简单的事。\n", "Nuance: 口语。")

    @Test
    fun aDirectAnswerNeedsNoTranslationModels() = runTest {
        val translator = FakeTranslator(ready = false, failDownload = true)
        val model = FakeModel(chunks = japaneseAnswer)
        for (path in listOf(AnswerPath.DIRECT, AnswerPath.ENGLISH_SELF)) {
            val updates = lookUp(engine(model, translator), LookupLanguage.JAPANESE, path)
            val last = updates.last() as LookupUpdate.Answer
            assertTrue(last.done)
            assertEquals("とても簡単なこと。", last.lines.first().text)
        }
        assertEquals("nothing downloaded", emptyList<String>(), translator.downloads)
    }

    @Test
    fun aDirectAnswerInAnotherLanguageIsNotShownWhenItCannotBeTranslated() = runTest {
        for (found in listOf(null, bilingual)) {
            val translator = FakeTranslator(ready = false, failDownload = true)
            val engine = dictionaryEngine(FakeModel(chunks = chineseAnswer), translator, found)
            val updates = engine.lookUp(cakeRequest(), AnswerPath.DIRECT).toList()

            assertTrue(LookupUpdate.DownloadingTranslation(LookupLanguage.JAPANESE) in updates)
            val shown = updates.filterIsInstance<LookupUpdate.Answer>()
            assertTrue(shown.none { answer -> answer.lines.any { "非常" in it.text } })
            if (found == null) {
                val reason = LookupMessage.TranslationDownloadFailed(LookupLanguage.JAPANESE)
                assertEquals(LookupUpdate.Unavailable(reason), updates.last())
            } else {
                val last = shown.last()
                assertTrue(last.done)
                assertTrue(last.sections.first() is AnswerSection.Dictionary)
                assertEquals(
                    AnswerNote.NotTranslated(LookupLanguage.JAPANESE),
                    last.sections.last().lines.single().note,
                )
            }
        }
    }

    @Test
    fun aDirectAnswerInAnotherLanguageDownloadsTheModelsAndIsTranslated() = runTest {
        val translator = FakeTranslator(ready = false)
        val updates =
            lookUp(engine(FakeModel(chunks = chineseAnswer), translator), LookupLanguage.JAPANESE, AnswerPath.DIRECT)
        assertEquals(1, translator.downloads.size)
        assertEquals("[ja] 非常简单的事。", updates.last().shown()[1])
    }

    @Test
    fun theModelTakingOverDecidesWhetherTranslationModelsAreNeeded() = runTest {
        for (path in AnswerPath.entries) {
            val translator = FakeTranslator(ready = false)
            val local = FakeModel(chunks = japaneseAnswer, answerPath = path, modelName = "Qwen")
            val explainer = Explainer(FailingModel(), ModelGate(), log, clock = { 0L }, local = { local })
            val updates = lookUp(LookupEngine(explainer, translator, log), LookupLanguage.JAPANESE, AnswerPath.DIRECT)
            assertTrue((updates.last() as LookupUpdate.Answer).done)
            assertEquals(path.name, if (path == AnswerPath.ENGLISH_ML_KIT) 1 else 0, translator.downloads.size)
        }
    }

    @Test
    fun withoutAModelOrTranslationModelsTheCardSaysTheDownloadFailed() = runTest {
        val updates = engine(
            FakeModel(LanguageModel.Availability.UNAVAILABLE),
            FakeTranslator(ready = false, failDownload = true),
        ).lookUp(request(LookupLanguage.JAPANESE)).toList().filterNot { it is LookupUpdate.Asking }

        assertEquals(
            LookupUpdate.Unavailable(LookupMessage.TranslationDownloadFailed(LookupLanguage.JAPANESE)),
            updates.last(),
        )
    }

    /** Answers the first [answers] requests, then starts an answer and fails, as on the Pixel (#73). */
    private class FailingModel(val answers: List<String> = emptyList()) : LanguageModel {
        var asked = 0

        override suspend fun availability() = LanguageModel.Availability.AVAILABLE

        override suspend fun download(): String? = null

        override fun generate(prompt: String): Flow<String> = flow {
            val answer = answers.getOrNull(asked++)
            emit(answer ?: "Meaning: half an answer.\nNuance: ca")
            if (answer == null) throw IllegalStateException("INFERENCE_ERROR code 0 UNKNOWN")
        }
    }

    /** The sheet's cards after each update of [request]'s lookup, the last one as it stays. */
    private suspend fun cards(
        gemini: LanguageModel,
        local: LanguageModel?,
        request: LookupRequest,
        result: DictionaryResult? = null,
        sensePick: SensePickSetting = SensePickSetting.DEFAULT,
    ): List<LookupCard> {
        val engine = LookupEngine(
            Explainer(gemini, ModelGate(), log, clock = { 0L }, local = { local }),
            FakeTranslator(),
            log,
        ) { result }
        val updates = LookupUpdates({ text, _ -> listOf(0 until text.length) })
        var stack = LookupStack.of(LookupCard(request, LookupStatus.Loading))
        return engine.lookUp(request, sensePick = sensePick).toList().map { update ->
            stack = updates.change(request, update)(stack)
            stack.top
        }
    }

    private val LookupCard.sections: List<AnswerSection> get() = (status as LookupStatus.Answer).sections

    @Test
    fun afterGeminiNanoFailsTheCardWaitsForTheOnDeviceModelWithoutTheHalfAnswer() = runTest {
        val local = FakeModel(modelName = "Qwen")
        val cards = cards(FailingModel(), local, request(LookupLanguage.ENGLISH), entry(LookupLanguage.ENGLISH))

        val limited = cards.indexOfFirst { it.limited != null }
        assertEquals(LookupMessage.GeminiNotResponding, cards[limited].limited)
        for (card in cards.drop(limited + 1)) {
            assertTrue(card.sections.lines.none { "half an answer" in it.text })
            assertTrue("the entry stays", card.sections.first() is AnswerSection.Dictionary)
        }
        val waiting = cards.first {
            it.limited != null && (it.sections.last() as? AnswerSection.Explanation)?.lines?.isEmpty() == true
        }
        assertEquals(LookupSource.OnDevice("Qwen"), (waiting.sections.last() as AnswerSection.Explanation).source)
        val last = cards.last()
        assertTrue((last.status as LookupStatus.Answer).done)
        assertTrue(last.sections.lines.any { it.text == "to learn how to do something." })
    }

    @Test
    fun withNoModelLeftTheEntryStaysAndTheCardSaysWhy() = runTest {
        for ((local, reason) in listOf(
            null to LookupMessage.GeminiNotResponding,
            FailingModel() to LookupMessage.OnDeviceModelFailed,
        )) {
            val last = cards(
                FailingModel(),
                local,
                request(LookupLanguage.ENGLISH),
                entry(LookupLanguage.ENGLISH),
            ).last()
            assertEquals(reason, last.limited)
            assertTrue((last.status as LookupStatus.Answer).done)
            assertTrue(last.sections.single() is AnswerSection.Dictionary)
        }
    }

    @Test
    fun withNoModelLeftAndNoEntryATranslationShows() = runTest {
        val last = cards(FailingModel(), null, request(LookupLanguage.JAPANESE)).last()
        assertEquals(LookupMessage.GeminiNotResponding, last.limited)
        assertEquals(2, (last.status as LookupStatus.NoEntry).translation.size)
    }

    @Test
    fun theOnDeviceModelPicksTheSenseWhenGeminiNanoFails() = runTest {
        for (setting in listOf(SensePickSetting.DEFAULT, SensePickSetting.ON)) {
            val gemini = FailingModel()
            val local = FakeModel(chunks = listOf("Sense: 2\nReason: Easy."), modelName = "Qwen")
            val last = cards(gemini, local, cakeRequest(), bilingual, setting).last()

            assertEquals(LookupSource.OnDevice("Qwen"), (last.sections.last() as AnswerSection.InContext).source)
            assertEquals(LookupMessage.GeminiNotResponding, last.limited)
            assertEquals(1, gemini.asked)
        }
    }

    @Test
    fun explainingAfterAFailedPickDoesNotAskGeminiNanoAgain() = runTest {
        for (setting in listOf(SensePickSetting.DEFAULT, SensePickSetting.ON)) {
            val gemini = FailingModel()
            val local = FakeModel(chunks = listOf("Sense: none"), then = englishAnswerChunks, modelName = "Qwen")
            val last = cards(gemini, local, cakeRequest(), bilingual, setting).last()

            assertEquals(1, gemini.asked)
            assertEquals(2, local.prompts.size)
            assertEquals(LookupSource.OnDevice("Qwen"), (last.sections.last() as AnswerSection.Explanation).source)
        }
    }

    @Test
    fun whenNoModelCanPickASenseNoneIsAskedToExplain() = runTest {
        for (setting in listOf(SensePickSetting.DEFAULT, SensePickSetting.ON)) {
            val gemini = FailingModel()
            val local = FailingModel()
            val last = cards(gemini, local, cakeRequest(), bilingual, setting).last()

            assertEquals(1, gemini.asked)
            assertEquals(1, local.asked)
            assertEquals(LookupMessage.OnDeviceModelFailed, last.limited)
            assertTrue(last.sections.first() is AnswerSection.Dictionary)
            assertTrue("the sentence's translation", last.sections.last() is AnswerSection.Translation)
            assertTrue((last.status as LookupStatus.Answer).done)
        }
    }

    @Test
    fun byDefaultGeminiNanoExplainsGroundedInTheSenses() = runTest {
        val gemini = FakeModel(chunks = englishAnswerChunks)
        val local = FakeModel(chunks = listOf("Sense: 2"), modelName = "Qwen")
        val last = cards(gemini, local, cakeRequest(), bilingual).last()

        assertTrue(last.sections.first() is AnswerSection.Dictionary)
        assertEquals(LookupSource.GeminiNano, (last.sections.last() as AnswerSection.Explanation).source)
        val prompt = gemini.prompts.single()
        assertFalse(prompt.contains("Which dictionary sense"))
        assertTrue("the senses ground it", prompt.contains("お茶の子"))
        assertTrue(local.prompts.isEmpty())
        assertTrue(log.lines.toString(), log.lines.none { "dictionary senses" in it || "Sense pick" in it })
    }

    @Test
    fun byDefaultTheOnDeviceModelPicksWithoutGeminiNanoUnlessTurnedOff() = runTest {
        val gemini = FakeModel(LanguageModel.Availability.UNAVAILABLE)
        val picking = FakeModel(chunks = listOf("Sense: 2"), modelName = "Qwen")
        val picked = cards(gemini, picking, cakeRequest(), bilingual).last()
        assertEquals(LookupSource.OnDevice("Qwen"), (picked.sections.last() as AnswerSection.InContext).source)

        val explaining = FakeModel(chunks = englishAnswerChunks, modelName = "Qwen")
        val explained = cards(gemini, explaining, cakeRequest(), bilingual, SensePickSetting.OFF).last()
        assertTrue(explained.sections.last() is AnswerSection.Explanation)
    }

    @Test
    fun byDefaultAFailingGeminiNanoWithNoOtherModelLeavesTheEntryAndSaysWhy() = runTest {
        val gemini = FailingModel()
        val last = cards(gemini, null, cakeRequest(), bilingual).last()
        assertEquals(1, gemini.asked)
        assertEquals(LookupMessage.GeminiNotResponding, last.limited)
        assertTrue(last.sections.first() is AnswerSection.Dictionary)
        assertTrue((last.status as LookupStatus.Answer).done)
        assertTrue(last.sections.lines.none { "half an answer" in it.text })
    }

    /** Gemini Nano that can't be asked now: its download fails, or it stays busy through every retry. */
    private class RefusingModel(val availability: LanguageModel.Availability) : LanguageModel {
        override suspend fun availability() = availability

        override suspend fun download(): String? = "offline"

        override fun generate(prompt: String): Flow<String> = flow { throw IllegalStateException("BUSY") }
    }

    @Test
    fun aSameLanguageLookupWithoutAnEntrySaysWhyGeminiNanoCantAnswerNow() = runTest {
        for ((availability, reason) in listOf(
            LanguageModel.Availability.AVAILABLE to LookupMessage.GeminiBusy,
            LanguageModel.Availability.DOWNLOADABLE to LookupMessage.GeminiDownloadFailed,
        )) {
            val last = cards(RefusingModel(availability), null, request(LookupLanguage.ENGLISH)).last()
            assertEquals(LookupStatus.Unavailable(reason), last.status)
        }
    }

    @Test
    fun aSameLanguageLookupWithoutAnEntrySaysWhichModelFailed() = runTest {
        for ((local, reason) in listOf(
            null to LookupMessage.GeminiNotResponding,
            FailingModel() to LookupMessage.OnDeviceModelFailed,
        )) {
            val last = cards(FailingModel(), local, request(LookupLanguage.ENGLISH)).last()
            assertEquals(reason, last.limited)
            assertEquals(emptyList<AnswerLine>(), (last.status as LookupStatus.NoEntry).translation)
        }
    }
}
