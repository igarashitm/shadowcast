package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.LfmPrompt
import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.debug.RecordingLogger
import io.github.igarashitm.shadowcast.dictionary.DictionaryEntry
import io.github.igarashitm.shadowcast.dictionary.DictionaryHit
import io.github.igarashitm.shadowcast.dictionary.Sense
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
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

/** Japanese lookups that a local model made for Japanese explains below the dictionary entry (#93). */
class JapaneseExplanationTest {
    private class Model(
        override val modelName: String,
        val availability: LanguageModel.Availability = LanguageModel.Availability.AVAILABLE,
        val answer: suspend FlowCollector<String>.() -> Unit,
    ) : LanguageModel {
        val prompts = mutableListOf<String>()

        override suspend fun availability() = availability

        override suspend fun download(): String? = null

        override fun generate(prompt: String): Flow<String> = flow {
            prompts += prompt
            answer()
        }
    }

    private object MlKit : Translator {
        override suspend fun isReady(source: String, target: String) = true

        override suspend fun download(source: String, target: String) = Unit

        override suspend fun translate(text: String, source: String, target: String) = "ML Kit: $text"
    }

    private val lfm = Model("LFM") { for (piece in listOf("「piece", " of cake」", "は簡単", "なこと。")) emit(piece) }
    private val qwen = Model("Qwen") { emit("Meaning: very easy.") }
    private val source = LookupSource.OnDevice("LFM")
    private val gate = ModelGate()
    private val log = RecordingLogger()

    private val request = LookupRequest(
        "piece of cake",
        "the test was a piece of cake. We",
        null,
        LookupLanguage.ENGLISH,
        LookupLanguage.JAPANESE,
        passage = "It rained. The test was a piece of cake. We left.",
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

    private fun engine(model: LanguageModel? = lfm, local: LanguageModel? = null, entry: DictionaryResult? = found) =
        LookupEngine(
            Explainer(
                Model("Gemini Nano", LanguageModel.Availability.UNAVAILABLE) { },
                gate,
                RecordingLogger(),
                local = { local },
            ),
            MlKit,
            log,
            japanese = JapaneseExplanation(gate) { model },
        ) { entry }

    private fun List<LookupUpdate>.answers() = filterIsInstance<LookupUpdate.Answer>()

    private fun LookupUpdate.Answer.texts(of: LookupSource = source) =
        sections.filterIsInstance<AnswerSection.Explanation>().filter { it.source == of }.flatMap { it.lines }
            .map { it.text }

    @Test
    fun theEntryShowsFirstThenTheMeaningAsItIsWritten() = runTest {
        val updates = engine(local = qwen).lookUp(request).toList()
        val answers = updates.answers()
        assertTrue(answers.first().sections.single() is AnswerSection.Dictionary)
        assertFalse(answers.first().done)
        assertTrue(LookupUpdate.Asking(source) in updates)
        assertEquals(
            "from where it is Japanese",
            listOf("「piece of cake」は簡単", "「piece of cake」は簡単なこと。"),
            answers.drop(1).flatMap { it.texts() }.distinct(),
        )
        assertTrue(answers.last().done)
        assertEquals(answers.first().sections, answers.last().sections.dropLast(1))
        assertEquals(listOf(LfmPrompt.of(request.expression, checkNotNull(request.passage))), lfm.prompts)
        assertEquals("no general model as well", emptyList<String>(), qwen.prompts)
        assertTrue(log.lines.toString(), log.lines.any { it.startsWith("I Showed LFM's answer: 22 characters in") })
    }

    @Test
    fun withoutAnEntryTheMeaningStandsAlone() = runTest {
        val last = engine(entry = null).lookUp(request).toList().last() as LookupUpdate.Answer
        assertEquals(listOf("「piece of cake」は簡単なこと。"), last.texts())
    }

    @Test
    fun theSameLookupAgainShowsTheAnswerFromBefore() = runTest {
        val engine = engine()
        val first = engine.lookUp(request).toList().last()
        assertEquals(first, gate.withModel { engine.lookUp(request).toList().last() })
        assertEquals(1, lfm.prompts.size)
        engine.lookUp(request.copy(passage = "A piece of cake, please.")).toList()
        assertEquals("another passage is another question", 2, lfm.prompts.size)
    }

    @Test
    fun anAnswerInAnotherLanguageIsTranslatedAndNotRemembered() = runTest {
        val english = Model("LFM") { emit("Something very easy.") }
        val engine = engine(english)
        repeat(2) {
            val answers = engine.lookUp(request).toList().answers()
            assertTrue(answers.dropLast(1).none { "Something very easy." in it.texts() })
            assertTrue(answers.last().texts().toString(), "ML Kit: Something very easy." in answers.last().texts())
        }
        assertEquals(2, english.prompts.size)
    }

    @Test
    fun aFailedOrEmptyAnswerFallsBackToTheUsualOne() = runTest {
        val cutOff = Model("LFM") {
            emit("簡単な")
            throw IOException("no memory")
        }
        for (broken in listOf(cutOff, Model("LFM") { emit(" ") })) {
            val last = engine(broken, qwen).lookUp(request).toList().last() as LookupUpdate.Answer
            assertTrue(last.sections.first() is AnswerSection.Dictionary)
            assertEquals(emptyList<String>(), last.texts())
            assertTrue(last.texts(LookupSource.OnDevice("Qwen")).isNotEmpty())
        }
        val last = engine(cutOff, entry = null).lookUp(request).toList().last()
        assertTrue("ML Kit still translates", last.toString().contains("ML Kit: "))
    }

    @Test
    fun otherLanguagesAndDevicesWithoutTheModelStayAsTheyWere() = runTest {
        val english = request.copy(answer = LookupLanguage.ENGLISH)
        val fromJapanese = request.copy(source = LookupLanguage.JAPANESE)
        for (other in listOf(english, fromJapanese)) engine().lookUp(other).toList()
        assertEquals(emptyList<String>(), lfm.prompts)
        assertTrue(engine(model = null).lookUp(request).toList().none { it is LookupUpdate.Asking })
    }

    @Test
    fun theEntryDoesntWaitForATranscriptionAndCancellingStopsTheAnswer() = runTest {
        val slow = Model("LFM") { awaitCancellation() }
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
    fun anErrorFromStoppingItIsNotAFailedAnswer() = runTest {
        val stopped = Model("LFM") {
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
                JapaneseExplanation.hasGemini(Model("Gemini Nano", availability) { }),
            )
        }
        val broken = object : LanguageModel by lfm {
            override suspend fun availability() = throw IllegalStateException("BUSY")
        }
        assertTrue(JapaneseExplanation.hasGemini(broken))
    }
}
