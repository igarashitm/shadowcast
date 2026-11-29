package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.debug.RecordingLogger
import io.github.igarashitm.shadowcast.dictionary.DictionaryEntry
import io.github.igarashitm.shadowcast.dictionary.DictionaryHit
import io.github.igarashitm.shadowcast.dictionary.Pronunciation
import io.github.igarashitm.shadowcast.dictionary.Sense
import java.io.IOException
import kotlinx.coroutines.flow.Flow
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
    ) : LanguageModel {
        val prompts = mutableListOf<String>()

        override suspend fun availability() = availability

        override suspend fun download(): String? = null

        override fun generate(prompt: String): Flow<String> {
            prompts += prompt
            return flowOf(*chunks.toTypedArray())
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

    private suspend fun lookUp(engine: LookupEngine, language: LookupLanguage, direct: Boolean = false) =
        engine.lookUp(request(language), direct).toList()

    private fun LookupUpdate.shown(): List<String> = (this as LookupUpdate.Answer).lines.map { line ->
        line.note?.toString() ?: line.label?.let { "$it: ${line.text}" } ?: line.text
    }

    @Test
    fun englishStreamsAndFinishes() = runTest {
        val updates = lookUp(engine(), LookupLanguage.ENGLISH)

        assertEquals(listOf("Meaning: to learn how to do something."), updates.first().shown())
        val last = updates.last() as LookupUpdate.Answer
        assertTrue(last.done)
        assertEquals("You'll get the hang of it soon.", last.lines.last().text)
        assertTrue(last.lines.all { it.language == LookupLanguage.ENGLISH })
    }

    @Test
    fun japaneseTranslatesEveryFieldWithJapaneseLabels() = runTest {
        val last = lookUp(engine(), LookupLanguage.JAPANESE).last() as LookupUpdate.Answer

        assertEquals(
            listOf(
                "「[ja] get the hang of it」",
                "意味: [ja] to learn how to do something.",
                "ニュアンス: [ja] casual idiom.",
                "例文: You'll get the hang of it soon.",
                "[ja] You'll get the hang of it soon.",
            ),
            last.shown(),
        )
        assertEquals(
            listOf(LookupLanguage.JAPANESE, LookupLanguage.JAPANESE, LookupLanguage.JAPANESE, LookupLanguage.ENGLISH),
            last.lines.take(4).map { it.language },
        )
        assertEquals(LookupLanguage.JAPANESE, last.lines.last().language)
        assertTrue(last.done)
    }

    @Test
    fun otherLanguagesTranslateTheLabelsToo() = runTest {
        val last = lookUp(engine(), LookupLanguage.of("es")).last()
        assertTrue(last.shown()[1], last.shown()[1].startsWith("[es] Meaning: [es] to learn"))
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

        val answer = updates.single() as LookupUpdate.Answer
        assertTrue(answer.done)
        assertEquals("「[ja] get the hang of it」", answer.lines[0].text)
        assertEquals("[ja] You'll get the hang of it.", answer.lines[1].text)
        assertEquals(
            AnswerNote.MachineTranslationOnly(LookupMessage.GeminiUnavailable),
            answer.lines.last().note,
        )
        assertEquals(null, answer.lines.last().language)
    }

    @Test
    fun withoutGeminiNanoEnglishIsUnavailable() = runTest {
        val updates = lookUp(engine(FakeModel(LanguageModel.Availability.UNAVAILABLE)), LookupLanguage.ENGLISH)
        assertEquals(
            LookupMessage.SameLanguage(LookupMessage.GeminiUnavailable, LookupLanguage.ENGLISH),
            (updates.single() as LookupUpdate.Unavailable).reason,
        )
    }

    @Test
    fun directAnswerAsksGeminiInTheLanguageWithoutTranslating() = runTest {
        val model = FakeModel()
        val translator = FakeTranslator(ready = false)
        val last = lookUp(
            engine(model, translator),
            LookupLanguage.JAPANESE,
            direct = true,
        ).last() as LookupUpdate.Answer

        assertTrue(model.prompts.single().contains("Write the explanations in Japanese"))
        assertTrue(translator.downloads.isEmpty())
        assertEquals("Meaning", last.lines.first().label)
        assertEquals(LookupLanguage.JAPANESE, last.lines.first().language)
        assertEquals(LookupLanguage.ENGLISH, last.lines.last().language)
    }

    @Test
    fun japaneseExpressionIsExplainedAsJapaneseAndAnsweredInJapanese() = runTest {
        val model = FakeModel(chunks = listOf("Meaning: a tributary.\nExample: 川の支流を歩いた。"))
        val translator = FakeTranslator()
        val request =
            LookupRequest("支流", "支流は本流に注ぐ川です。", "About rivers", LookupLanguage.JAPANESE, LookupLanguage.JAPANESE)
        val last = engine(model, translator).lookUp(request).toList().last() as LookupUpdate.Answer

        assertTrue(model.prompts.single().contains("Explain the Japanese expression \"支流\""))
        assertEquals(
            listOf(
                AnswerNote.NotValidated("ja").toString(),
                "意味: [ja] a tributary.",
                "例文: 川の支流を歩いた。",
            ),
            last.shown(),
        )
        assertEquals(listOf(null, LookupLanguage.JAPANESE, LookupLanguage.JAPANESE), last.lines.map { it.language })
        assertEquals(listOf("en" to "ja"), translator.pairs)
    }

    @Test
    fun withoutGeminiNanoTranslatesFromTheExpressionsLanguage() = runTest {
        val translator = FakeTranslator()
        val request = LookupRequest("支流", "支流は本流に注ぐ。", null, LookupLanguage.JAPANESE, LookupLanguage.ENGLISH)
        val answer = engine(FakeModel(LanguageModel.Availability.UNAVAILABLE), translator).lookUp(request)
            .toList().single() as LookupUpdate.Answer

        assertEquals("「[en] 支流」", answer.lines[0].text)
        assertEquals(listOf("ja" to "en", "ja" to "en"), translator.pairs)
    }

    @Test
    fun withoutGeminiNanoTheSameLanguageIsUnavailable() = runTest {
        val request = LookupRequest("支流", "支流は本流に注ぐ。", null, LookupLanguage.JAPANESE, LookupLanguage.JAPANESE)
        val updates = engine(FakeModel(LanguageModel.Availability.UNAVAILABLE)).lookUp(request).toList()

        assertEquals(
            LookupMessage.SameLanguage(LookupMessage.GeminiUnavailable, LookupLanguage.JAPANESE),
            (updates.single() as LookupUpdate.Unavailable).reason,
        )
    }

    @Test
    fun explanationsOfJapaneseAreMarkedAsPossiblyUnreliable() = runTest {
        val japanese = engine().lookUp(request(LookupLanguage.JAPANESE, source = LookupLanguage.JAPANESE)).toList()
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
    )

    private fun dictionaryEngine(
        model: FakeModel,
        translator: Translator = FakeTranslator(),
        result: DictionaryResult?,
    ) = LookupEngine(Explainer(model, ModelGate(), log, clock = { 0L }), translator, log) { result }

    @Test
    fun withoutGeminiNanoTheDictionaryAnswersInsteadOfUnavailable() = runTest {
        val engine =
            dictionaryEngine(FakeModel(LanguageModel.Availability.UNAVAILABLE), result = entry(LookupLanguage.ENGLISH))
        val updates = engine.lookUp(request(LookupLanguage.ENGLISH)).toList()
        assertTrue(updates.none { it is LookupUpdate.Unavailable })
        val last = updates.last() as LookupUpdate.Answer
        assertTrue(last.done)
        assertEquals(
            listOf(
                "get the hang of · verb",
                "1: (idiomatic) To begin to understand.",
                "“You'll get the hang of it.”",
                "From Wiktionary, by its contributors, CC BY-SA 4.0 and GFDL.",
            ),
            last.shown(),
        )
        assertNull(last.lines.last().language)
    }

    @Test
    fun withGeminiNanoTheEntryStaysOnTopAndTheExplanationStreamsInUnderIt() = runTest {
        val updates = dictionaryEngine(
            FakeModel(),
            result = entry(LookupLanguage.ENGLISH),
        ).lookUp(request(LookupLanguage.ENGLISH)).toList()
        assertEquals("get the hang of · verb", (updates.first() as LookupUpdate.Answer).shown().first())
        val last = updates.last() as LookupUpdate.Answer
        assertEquals("get the hang of · verb", last.shown().first())
        val shown = last.shown()
        assertTrue(
            shown.toString(),
            shown.indexOf("1: (idiomatic) To begin to understand.") <
                shown.indexOf("Meaning: to learn how to do something."),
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
        val last = engine.lookUp(request).toList().last() as LookupUpdate.Answer
        val sense = last.lines.first { it.label == "1" }
        assertEquals("(idiomatic) [en] あることを行うこと。", sense.text)
        assertEquals(LookupLanguage.ENGLISH, sense.language)
        assertTrue(last.shown().any { it.startsWith("「[en] 行動」") })
    }

    @Test
    fun noEntryKeepsTheOldBehaviour() = runTest {
        val updates = dictionaryEngine(
            FakeModel(LanguageModel.Availability.UNAVAILABLE),
            result = null,
        ).lookUp(request(LookupLanguage.ENGLISH)).toList()
        assertTrue(updates.last() is LookupUpdate.Unavailable)
    }

    @Test
    fun geminiNanoIsGroundedInTheDictionarysSenses() = runTest {
        val model = FakeModel()
        dictionaryEngine(
            model,
            result = entry(LookupLanguage.ENGLISH, "To begin to understand."),
        ).lookUp(request(LookupLanguage.ENGLISH)).toList()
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
        ).lookUp(request).toList().last()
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
        ).lookUp(request(LookupLanguage.ENGLISH)).toList().last() as LookupUpdate.Answer
        assertEquals("get · verb", last.lines[0].text)
        assertTrue(last.lines[0].common)
        assertEquals(
            AnswerNote.Pronunciations(listOf(PronunciationItem("/ɡɛt/", null, listOf("US")))),
            last.lines[1].note,
        )
        assertNull(last.lines[1].language)
        assertEquals("", last.lines[1].text)
    }
}
