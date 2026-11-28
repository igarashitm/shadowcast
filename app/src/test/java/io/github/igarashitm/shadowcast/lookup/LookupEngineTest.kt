package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.debug.RecordingLogger
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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

        override suspend fun isReady(source: String, target: String) = ready

        override suspend fun download(source: String, target: String) {
            downloads += target
            if (failDownload) throw IOException("offline")
            ready = true
        }

        override suspend fun translate(text: String, source: String, target: String) = "[$target] $text"
    }

    private val log = RecordingLogger()

    private fun engine(model: FakeModel = FakeModel(), translator: Translator = FakeTranslator()) =
        LookupEngine(Explainer(model, ModelGate(), log, clock = { 0L }), translator, log)

    private suspend fun lookUp(engine: LookupEngine, language: LookupLanguage, direct: Boolean = false) =
        engine.lookUp("get the hang of it", "You'll get the hang of it.", null, language, direct).toList()

    @Test
    fun englishStreamsAndFinishes() = runTest {
        val updates = lookUp(engine(), LookupLanguage.ENGLISH)

        assertEquals(LookupUpdate.Text("Meaning: to learn how to do something.\n", done = false), updates.first())
        val last = updates.last() as LookupUpdate.Text
        assertTrue(last.done)
        assertTrue(last.text.endsWith("You'll get the hang of it soon."))
    }

    @Test
    fun japaneseTranslatesEveryFieldWithJapaneseLabels() = runTest {
        val last = lookUp(engine(), LookupLanguage.JAPANESE).last() as LookupUpdate.Text

        assertEquals(
            listOf(
                "「[ja] get the hang of it」 (get the hang of it)",
                "意味: [ja] to learn how to do something.",
                "ニュアンス: [ja] casual idiom.",
                "例文: You'll get the hang of it soon.",
                "[ja] You'll get the hang of it soon.",
            ),
            last.text.lines(),
        )
        assertTrue(last.done)
    }

    @Test
    fun otherLanguagesTranslateTheLabelsToo() = runTest {
        val last = lookUp(engine(), LookupLanguage.of("es")).last() as LookupUpdate.Text
        assertTrue(last.text, last.text.lines()[1].startsWith("[es] Meaning: [es] to learn"))
    }

    @Test
    fun firstUseDownloadsTheTranslationModel() = runTest {
        val translator = FakeTranslator(ready = false)
        val updates = lookUp(engine(translator = translator), LookupLanguage.JAPANESE)

        assertEquals(LookupUpdate.DownloadingTranslation(LookupLanguage.JAPANESE), updates.first())
        assertEquals(listOf("ja"), translator.downloads)
        assertTrue((updates.last() as LookupUpdate.Text).done)
    }

    @Test
    fun failedModelDownloadIsExplained() = runTest {
        val model = FakeModel()
        val updates = lookUp(engine(model, FakeTranslator(ready = false, failDownload = true)), LookupLanguage.JAPANESE)

        val reason = (updates.last() as LookupUpdate.Unavailable).reason
        assertTrue(reason, reason.startsWith("Couldn't download the Japanese translation model"))
        assertTrue(model.prompts.isEmpty())
    }

    @Test
    fun withoutGeminiNanoShowsATranslation() = runTest {
        val updates = lookUp(engine(FakeModel(LanguageModel.Availability.UNAVAILABLE)), LookupLanguage.JAPANESE)

        val text = (updates.single() as LookupUpdate.Text)
        assertTrue(text.done)
        assertEquals("「[ja] get the hang of it」 (get the hang of it)", text.text.lines()[0])
        assertEquals("[ja] You'll get the hang of it.", text.text.lines()[1])
        assertTrue(text.text.lines().last().startsWith("Machine translation only:"))
    }

    @Test
    fun withoutGeminiNanoEnglishIsUnavailable() = runTest {
        val updates = lookUp(engine(FakeModel(LanguageModel.Availability.UNAVAILABLE)), LookupLanguage.ENGLISH)
        assertTrue(updates.single() is LookupUpdate.Unavailable)
    }

    @Test
    fun directAnswerAsksGeminiInTheLanguageWithoutTranslating() = runTest {
        val model = FakeModel()
        val translator = FakeTranslator(ready = false)
        val last = lookUp(engine(model, translator), LookupLanguage.JAPANESE, direct = true).last() as LookupUpdate.Text

        assertTrue(model.prompts.single().contains("Write the explanations in Japanese"))
        assertTrue(translator.downloads.isEmpty())
        assertTrue(last.text.startsWith("Meaning: to learn"))
    }
}
