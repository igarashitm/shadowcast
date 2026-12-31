package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.debug.RecordingLogger
import io.github.igarashitm.shadowcast.dictionary.DictionaryEntry
import io.github.igarashitm.shadowcast.dictionary.DictionaryHit
import io.github.igarashitm.shadowcast.dictionary.Sense
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Japanese lookups whose sentence a local model translates below the dictionary entry (#93). */
class SentenceTranslationTest {
    private class Model(
        override val modelName: String,
        val availability: LanguageModel.Availability = LanguageModel.Availability.AVAILABLE,
        val answer: suspend () -> String,
    ) : LanguageModel {
        val prompts = mutableListOf<String>()

        override suspend fun availability() = availability

        override suspend fun download(): String? = null

        override fun generate(prompt: String): Flow<String> = flow {
            prompts += prompt
            emit(answer())
        }
    }

    private object MlKit : Translator {
        override suspend fun isReady(source: String, target: String) = true

        override suspend fun download(source: String, target: String) = Unit

        override suspend fun translate(text: String, source: String, target: String) = "ML Kit: $text"
    }

    private val cat = Model("CAT") { "テストはとても簡単だった。" }
    private val qwen = Model("Qwen") { "Meaning: very easy." }
    private val source = LookupSource.OnDevice("CAT")
    private val gate = ModelGate()
    private val log = RecordingLogger()

    private val request = LookupRequest(
        "piece of cake",
        "It rained. The test was a piece of cake. We left.",
        null,
        LookupLanguage.ENGLISH,
        LookupLanguage.JAPANESE,
        sentence = "The test was a piece of cake.",
    )
    private val found = DictionaryResult(
        DictionaryHit(
            "piece of cake",
            "piece of cake",
            listOf(DictionaryEntry("piece of cake", null, "noun", listOf(Sense("朝飯前", emptyList(), emptyList())))),
        ),
        LookupLanguage.JAPANESE,
        "CC BY-SA",
    )

    private fun engine(
        translator: LanguageModel? = cat,
        local: LanguageModel? = null,
        entry: DictionaryResult? = found,
    ) = LookupEngine(
        Explainer(
            Model("Gemini Nano", LanguageModel.Availability.UNAVAILABLE) { "" },
            gate,
            RecordingLogger(),
            local = { local },
        ),
        MlKit,
        log,
        sentences = SentenceTranslation(gate) { translator },
    ) { entry }

    private fun List<LookupUpdate>.answers() = filterIsInstance<LookupUpdate.Answer>()

    @Test
    fun theEntryShowsFirstThenTheSentenceBelowIt() = runTest {
        val updates = engine(local = qwen).lookUp(request).toList()
        val answers = updates.answers()
        assertTrue(answers.first().sections.single() is AnswerSection.Dictionary)
        assertFalse(answers.first().done)
        assertEquals("in progress", AnswerSection.Sentence(source, emptyList()), answers[1].sections.last())
        val last = updates.last() as LookupUpdate.Answer
        assertTrue(last.done)
        assertEquals(answers.first().sections, last.sections.dropLast(1))
        assertEquals(
            listOf("テストはとても簡単だった。"),
            (last.sections.last() as AnswerSection.Sentence).lines.map { it.text },
        )
        assertEquals("only the sentence is translated", listOf(request.sentence), cat.prompts)
        assertEquals("in place of an explanation", emptyList<String>(), qwen.prompts)
    }

    @Test
    fun withoutAnEntryTheCardSaysSoAboveTheTranslation() = runTest {
        val last = engine(entry = null).lookUp(request).toList().last() as LookupUpdate.NoEntry
        assertEquals(source, last.translatedBy)
        assertEquals(listOf("テストはとても簡単だった。"), last.translation.map { it.text })
    }

    @Test
    fun aFailedOrEmptyTranslationFallsBackToTheUsualAnswer() = runTest {
        for (broken in listOf(Model("CAT") { throw IOException("no memory") }, Model("CAT") { " " })) {
            val updates = engine(broken, qwen).lookUp(request).toList()
            val last = updates.last() as LookupUpdate.Answer
            assertTrue(last.sections.first() is AnswerSection.Dictionary)
            assertTrue(last.sections.toString(), last.sections.any { it is AnswerSection.Explanation })
            assertTrue(last.sections.none { it is AnswerSection.Sentence })
        }
        val last = engine(Model("CAT") { throw IOException("x") }, entry = null).lookUp(request).toList().last()
        assertTrue("ML Kit still translates", last.toString().contains("ML Kit: "))
    }

    @Test
    fun otherLanguagesAndDevicesWithoutTheModelStayAsTheyWere() = runTest {
        val english = request.copy(answer = LookupLanguage.ENGLISH)
        val fromJapanese = request.copy(source = LookupLanguage.JAPANESE)
        for (other in listOf(english, fromJapanese)) {
            assertTrue(engine().lookUp(other).toList().none { "Sentence(" in it.toString() })
        }
        assertEquals(emptyList<String>(), cat.prompts)
        assertTrue(engine(translator = null).lookUp(request).toList().none { "Sentence(" in it.toString() })
    }

    @Test
    fun theEntryDoesntWaitForATranscriptionAndCancellingStopsTheTranslation() = runTest {
        val slow = Model("CAT") { awaitCancellation() }
        val updates = mutableListOf<LookupUpdate>()
        val lookup = launch { engine(slow).lookUp(request).collect { updates += it } }
        runCurrent()
        assertEquals(1, slow.prompts.size)
        assertFalse(updates.answers().last().done)
        lookup.cancel()
        lookup.join()
        assertEquals("the gate is free again", "ok", gate.withModel { "ok" })
        gate.withModel {
            val first = engine().lookUp(request).first { it is LookupUpdate.Answer } as LookupUpdate.Answer
            assertTrue(first.sections.single() is AnswerSection.Dictionary)
        }
    }

    /** Stopping llama.cpp ends its call with an error, which once let a closed card go on to an explanation. */
    @Test
    fun anErrorFromStoppingItIsNotAFailedTranslation() = runTest {
        val stopped = Model("CAT") {
            try {
                awaitCancellation()
            } catch (_: CancellationException) {
                throw IOException("stopped")
            }
        }
        val lookup = launch { engine(stopped, qwen).lookUp(request).collect { } }
        runCurrent()
        lookup.cancel()
        lookup.join()
        assertEquals(emptyList<String>(), qwen.prompts)
        assertTrue(log.lines.toString(), log.lines.none { it.startsWith("W ") })
    }

    @Test
    fun geminiNanoCountsAsHereUnlessItSaysItIsnt() = runTest {
        for (availability in LanguageModel.Availability.entries) {
            assertEquals(
                availability != LanguageModel.Availability.UNAVAILABLE,
                SentenceTranslation.hasGemini(Model("Gemini Nano", availability) { "" }),
            )
        }
        val broken = object : LanguageModel by cat {
            override suspend fun availability() = throw IllegalStateException("BUSY")
        }
        assertTrue(SentenceTranslation.hasGemini(broken))
    }
}
