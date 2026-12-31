package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.debug.RecordingLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ExplainerTest {
    private class FakeModel(
        var availability: LanguageModel.Availability = LanguageModel.Availability.AVAILABLE,
        var downloadFailure: String? = null,
        val answer: (Int) -> Flow<String> = { flowOf("Meaning: ", "to understand") },
        override val answerPath: AnswerPath = AnswerPath.ENGLISH_ML_KIT,
        override val modelName: String? = null,
    ) : LanguageModel {
        var downloads = 0
        var prompts = mutableListOf<String>()

        override suspend fun availability() = availability

        override suspend fun download(): String? {
            downloads++
            return downloadFailure
        }

        override fun generate(prompt: String): Flow<String> {
            prompts += prompt
            return answer(prompts.size)
        }
    }

    private val log = RecordingLogger()

    /** The explainer's updates without [ExplainUpdate.Asking], which [whoIsAskedIsSaid] covers. */
    private fun explain(model: LanguageModel) =
        Explainer(model, ModelGate(), log, clock = { 0L }).explain("get the hang of it", "You'll get the hang of it.")
            .filterNot { it is ExplainUpdate.Asking }

    @Test
    fun streamsGrowingText() = runTest {
        val model = FakeModel()
        val updates = explain(model).toList()

        assertEquals(
            listOf(ExplainUpdate.Text("Meaning: "), ExplainUpdate.Text("Meaning: to understand")),
            updates,
        )
        assertEquals(LookupPrompt.build("get the hang of it", "You'll get the hang of it."), model.prompts.single())
    }

    @Test
    fun downloadsModelFirst() = runTest {
        val model = FakeModel(availability = LanguageModel.Availability.DOWNLOADABLE)
        val updates = explain(model).toList()

        assertEquals(ExplainUpdate.DownloadingModel, updates.first())
        assertEquals(1, model.downloads)
        assertEquals(ExplainUpdate.Text("Meaning: to understand"), updates.last())
    }

    @Test
    fun failedDownloadIsReported() = runTest {
        val model = FakeModel(availability = LanguageModel.Availability.DOWNLOADABLE, downloadFailure = "no network")
        val updates = explain(model).toList()

        assertEquals(ExplainUpdate.DownloadingModel, updates[0])
        assertEquals(ExplainUpdate.Unavailable(LookupMessage.GeminiDownloadFailed), updates[1])
        assertTrue(model.prompts.isEmpty())
    }

    @Test
    fun unavailableModelIsReported() = runTest {
        val model = FakeModel(availability = LanguageModel.Availability.UNAVAILABLE)
        val update = explain(model).toList().single()

        assertEquals(ExplainUpdate.Unavailable(LookupMessage.GeminiUnavailable), update)
        assertTrue(model.prompts.isEmpty())
    }

    @Test
    fun busyModelIsRetried() = runTest {
        val model = FakeModel(
            answer = { attempt ->
                flow {
                    if (attempt == 1) throw IllegalStateException("AICore failed: BUSY")
                    emit("Meaning: to learn")
                }
            },
        )
        val updates = explain(model).toList()

        assertEquals(listOf(ExplainUpdate.Text("Meaning: to learn")), updates)
        assertEquals(2, model.prompts.size)
        assertEquals(1_500, currentTime)
        assertTrue(log.lines.any { it == "W Gemini Nano busy (attempt 1 of 3)" })
    }

    @Test
    fun busyModelGivesUp() = runTest {
        val model = FakeModel(answer = { flow { throw IllegalStateException("ErrorCode 9") } })
        val updates = explain(model).toList()

        assertEquals(3, model.prompts.size)
        assertEquals(ExplainUpdate.Unavailable(LookupMessage.GeminiBusy), updates.single())
    }

    /** As on the Pixel: every request fails at once while the status stays available. */
    private fun failing(partial: String? = null, answerPath: AnswerPath = AnswerPath.ENGLISH_ML_KIT) = FakeModel(
        answer = {
            flow {
                partial?.let { emit(it) }
                throw IllegalStateException("INFERENCE_ERROR code 0 UNKNOWN")
            }
        },
        answerPath = answerPath,
        modelName = null,
    )

    private fun explainer(gemini: LanguageModel, local: LanguageModel?) =
        Explainer(gemini, ModelGate(), log, clock = { 0L }, local = { local })

    @Test
    fun whenGeminiNanoFailsTheOnDeviceModelAnswersByItsOwnPath() = runTest {
        val gemini = failing()
        val local = FakeModel(answerPath = AnswerPath.DIRECT, modelName = "Qwen")
        val updates = explainer(gemini, local)
            .explain("hang", "get the hang", answerIn = LookupLanguage.JAPANESE, geminiPath = AnswerPath.ENGLISH_SELF)
            .toList()

        assertEquals(
            listOf(
                ExplainUpdate.Asking(LookupSource.GeminiNano, LookupLanguage.JAPANESE),
                ExplainUpdate.Limited(LookupMessage.GeminiNotResponding),
                ExplainUpdate.Asking(LookupSource.OnDevice("Qwen"), LookupLanguage.JAPANESE),
                ExplainUpdate.Text("Meaning: "),
                ExplainUpdate.Text("Meaning: to understand"),
            ),
            updates,
        )
        assertEquals("not retried", 1, gemini.prompts.size)
        assertEquals(0, currentTime)
        assertTrue(local.prompts.single(), local.prompts.single().contains("Write the explanations in"))
        assertTrue(log.lines.toString(), "W Gemini Nano failed" in log.lines)
    }

    @Test
    fun whenGeminiNanoFailsWithoutAnOnDeviceModelTheCardIsToldWhy() = runTest {
        val gemini = failing()
        val updates = explainer(gemini, null).explain("hang", "get the hang").toList()

        assertEquals(ExplainUpdate.Unavailable(LookupMessage.GeminiNotResponding), updates.last())
        assertEquals(2, updates.size)
        assertEquals(1, gemini.prompts.size)
    }

    @Test
    fun geminiNanosPartialTextAndEnglishAnswerAreNotPassedOn() = runTest {
        val gemini = FakeModel(
            answer = { n ->
                if (n == 1) {
                    flowOf("Meaning: from Gemini\nNuance: casual")
                } else {
                    flow {
                        emit("Meaning: 途中")
                        throw IllegalStateException("INFERENCE_ERROR")
                    }
                }
            },
        )
        val local = FakeModel(
            answer = { n -> flowOf(if (n == 1) "Meaning: from Qwen\nNuance: casual" else "Meaning: 完成") },
            answerPath = AnswerPath.ENGLISH_SELF,
            modelName = "Qwen",
        )
        val updates = explainer(gemini, local)
            .explain("hang", "get the hang", answerIn = LookupLanguage.JAPANESE, geminiPath = AnswerPath.ENGLISH_SELF)
            .toList()

        assertEquals(ExplainUpdate.Text("Meaning: 完成"), updates.last())
        assertEquals("explained and translated by itself", 2, local.prompts.size)
        assertTrue(local.prompts[1], "from Qwen" in local.prompts[1] && "from Gemini" !in local.prompts[1])
    }

    @Test
    fun whenTheOnDeviceModelFailsTooTheLookupEnds() = runTest {
        val gemini = failing()
        val local = failing(partial = "Mea")
        val updates = explainer(gemini, local).explain("hang", "get the hang").toList()

        assertEquals(ExplainUpdate.Unavailable(LookupMessage.OnDeviceModelFailed), updates.last())
        assertEquals(1, gemini.prompts.size)
        assertEquals(1, local.prompts.size)
    }

    @Test
    fun aStatusCheckThatFailsCountsAsNotResponding() = runTest {
        val gemini = object : LanguageModel {
            override suspend fun availability(): LanguageModel.Availability = throw IllegalStateException("no service")

            override suspend fun download(): String? = null

            override fun generate(prompt: String): Flow<String> = flowOf()
        }
        val updates = explainer(gemini, FakeModel()).explain("hang", "get the hang").toList()
        assertEquals(ExplainUpdate.Limited(LookupMessage.GeminiNotResponding), updates.first())
        assertEquals(ExplainUpdate.Text("Meaning: to understand"), updates.last())
    }

    @Test
    fun aBusyGeminiNanoIsNotReplacedByTheOnDeviceModel() = runTest {
        val gemini = FakeModel(answer = { flow { throw IllegalStateException("BUSY") } })
        val local = FakeModel()
        val updates = explainer(gemini, local).explain("hang", "get the hang").toList()

        assertEquals(ExplainUpdate.Unavailable(LookupMessage.GeminiBusy), updates.last())
        assertEquals(3, gemini.prompts.size)
        assertEquals(3_000, currentTime)
        assertTrue(local.prompts.isEmpty())
    }

    @Test
    fun cancellationIsNoFailure() = runTest {
        val gemini = FakeModel(answer = { flow { throw CancellationException("closed") } })
        val local = FakeModel()
        val seen = mutableListOf<ExplainUpdate>()
        try {
            explainer(gemini, local).explain("hang", "get the hang").collect { seen += it }
            fail("expected the cancellation")
        } catch (e: CancellationException) {
            assertEquals("closed", e.message)
        }
        assertEquals(listOf(ExplainUpdate.Asking(LookupSource.GeminiNano)), seen)
        assertTrue(local.prompts.isEmpty())
    }

    @Test
    fun anErrorOfWhoeverShowsTheAnswerIsNotBlamedOnTheModel() = runTest {
        val local = FakeModel()
        try {
            explainer(FakeModel(), local).explain("hang", "get the hang").collect {
                if (it is ExplainUpdate.Text) throw IllegalArgumentException("translation failed")
            }
            fail("expected the error")
        } catch (e: IllegalArgumentException) {
            assertEquals("translation failed", e.message)
        }
        assertTrue(local.prompts.isEmpty())
    }

    @Test
    fun turnedOffNeverCallsModel() = runTest {
        val model = FakeModel()
        val update = Explainer(model, ModelGate(), log, enabled = { false }).explain("hang", "get the hang").toList()

        assertEquals(ExplainUpdate.Unavailable(LookupMessage.GeminiOff), update.single())
        assertTrue(model.prompts.isEmpty())
        assertEquals(0, model.downloads)
    }

    @Test
    fun withoutGeminiNanoADownloadedOnDeviceModelExplainsWithTheSameGroundedPrompt() = runTest {
        val gemini = FakeModel(LanguageModel.Availability.UNAVAILABLE)
        val local = FakeModel(answer = { flowOf("Meaning: ", "to learn by doing") })
        var askedFor: LookupLanguage? = null
        val updates = Explainer(gemini, ModelGate(), log, local = { language ->
            askedFor = language
            local
        }).explain(
            "hang",
            "get the hang of it",
            source = LookupLanguage.JAPANESE,
            senses = listOf("to learn how"),
        ).toList()
        assertEquals(ExplainUpdate.Text("Meaning: to learn by doing"), updates.last())
        assertEquals(ExplainUpdate.Limited(LookupMessage.GeminiUnavailable), updates.first())
        assertTrue(gemini.prompts.isEmpty())
        assertEquals(LookupLanguage.JAPANESE, askedFor)
        assertTrue(local.prompts.single(), local.prompts.single().contains("1. to learn how"))
    }

    @Test
    fun geminiTurnedOffAlsoUsesTheOnDeviceModel() = runTest {
        val local = FakeModel()
        val updates = Explainer(FakeModel(), ModelGate(), log, enabled = {
            false
        }, local = { local }).explain("hang", "get the hang").toList()
        assertEquals(ExplainUpdate.Text("Meaning: to understand"), updates.last())
        assertEquals(ExplainUpdate.Limited(LookupMessage.GeminiOff), updates.first())
        assertEquals(1, local.prompts.size)
    }

    @Test
    fun geminiNanoStaysFirstAndNoModelMeansUnavailableAsBefore() = runTest {
        val gemini = FakeModel()
        val local = FakeModel()
        Explainer(gemini, ModelGate(), log, local = { local }).explain("hang", "get the hang").toList()
        assertEquals(1, gemini.prompts.size)
        assertTrue(local.prompts.isEmpty())
        val none = Explainer(FakeModel(LanguageModel.Availability.UNAVAILABLE), ModelGate(), log, local = { null })
            .explain("hang", "get the hang").toList()
        assertEquals(ExplainUpdate.Unavailable(LookupMessage.GeminiUnavailable), none.single())
    }

    @Test
    fun theOnDeviceModelAnswersInsideTheModelGateSoTranscriptionWaits() = runTest {
        val gate = ModelGate()
        var gateHeldWhileAnswering = false
        val local = object : LanguageModel {
            override suspend fun availability() = LanguageModel.Availability.AVAILABLE

            override suspend fun download(): String? = null

            override fun generate(prompt: String): Flow<String> = flow {
                gateHeldWhileAnswering = gate.mutex.isLocked
                emit("Meaning: x")
            }
        }
        Explainer(FakeModel(LanguageModel.Availability.UNAVAILABLE), gate, log, local = {
            local
        }).explain("hang", "get the hang").toList()
        assertTrue(gateHeldWhileAnswering)
        assertTrue(!gate.mutex.isLocked)
    }

    @Test
    fun whoIsAskedIsSaid() = runTest {
        val gemini = Explainer(FakeModel(), ModelGate(), log).explain("hang", "get the hang").toList()
        assertEquals(ExplainUpdate.Asking(LookupSource.GeminiNano), gemini.first())
        val asked = { path: AnswerPath ->
            val local = FakeModel(answerPath = path, modelName = "Qwen")
            Explainer(FakeModel(LanguageModel.Availability.UNAVAILABLE), ModelGate(), log, local = { local })
        }
        val byDefault = asked(AnswerPath.ENGLISH_ML_KIT)
            .explain("hang", "get the hang", answerIn = LookupLanguage.JAPANESE).toList()
        assertEquals(
            "explained in English for ML Kit",
            ExplainUpdate.Asking(LookupSource.OnDevice("Qwen"), LookupLanguage.ENGLISH),
            byDefault.first { it is ExplainUpdate.Asking },
        )
        val onDevice = asked(AnswerPath.DIRECT)
            .explain("hang", "get the hang", answerIn = LookupLanguage.JAPANESE).toList()
        assertEquals(
            ExplainUpdate.Asking(LookupSource.OnDevice("Qwen"), LookupLanguage.JAPANESE),
            onDevice.first { it is ExplainUpdate.Asking },
        )

        val direct = Explainer(FakeModel(), ModelGate(), log)
            .explain(
                "hang",
                "get the hang",
                answerIn = LookupLanguage.JAPANESE,
                geminiPath = AnswerPath.DIRECT,
            ).toList()
        assertEquals(ExplainUpdate.Asking(LookupSource.GeminiNano, LookupLanguage.JAPANESE), direct.first())
    }

    @Test
    fun anOnDeviceModelThatCannotLoadEndsTheLookup() = runTest {
        val broken = object : LanguageModel by FakeModel(modelName = "Qwen") {
            override suspend fun answering(block: suspend ((String) -> Flow<String>) -> Unit) =
                throw IllegalStateException("can't load")
        }
        val updates = explainer(FakeModel(LanguageModel.Availability.UNAVAILABLE), broken)
            .explain("get it", "I got it.").toList()
        assertEquals(ExplainUpdate.Unavailable(LookupMessage.OnDeviceModelFailed), updates.last())
    }

    @Test
    fun aSelfTranslatingModelIsAskedTwiceInOneAnswerWhileHoldingTheGate() = runTest {
        val gate = ModelGate()
        var holds = 0
        var answers = 0
        val local = FakeModel(
            answer = { n ->
                if (n == 1) {
                    flowOf("Some preamble\n", "Meaning: to understand\nNuance: casual\nExample: I got it.")
                } else {
                    flowOf("Meaning: 分かる", "\nNuance: くだけた\nExample: I got it.")
                }
            },
            answerPath = AnswerPath.ENGLISH_SELF,
            modelName = "Qwen",
        )
        val counting = object : LanguageModel by local {
            override val answerPath = local.answerPath
            override val modelName = local.modelName

            override fun generate(prompt: String): Flow<String> {
                if (gate.mutex.isLocked) holds++
                return local.generate(prompt)
            }

            override suspend fun answering(block: suspend ((String) -> Flow<String>) -> Unit) {
                answers++
                block(::generate)
            }
        }
        val updates = Explainer(FakeModel(LanguageModel.Availability.UNAVAILABLE), gate, log, local = { counting })
            .explain("get it", "I got it.", answerIn = LookupLanguage.JAPANESE).toList()

        assertEquals(ExplainUpdate.Asking(LookupSource.OnDevice("Qwen"), LookupLanguage.JAPANESE), updates[1])
        assertEquals(
            "only the translation is shown",
            listOf(
                ExplainUpdate.Text("Meaning: 分かる"),
                ExplainUpdate.Text("Meaning: 分かる\nNuance: くだけた\nExample: I got it."),
            ),
            updates.filterIsInstance<ExplainUpdate.Text>(),
        )
        assertEquals(
            "its own fields, without the preamble",
            LookupPrompt.translation(
                "get it",
                "Meaning: to understand\nExample: I got it.",
                LookupLanguage.JAPANESE,
            ),
            local.prompts[1],
        )
        assertEquals(2, holds)
        assertTrue(log.lines.toString(), "I Answer path for Qwen: ENGLISH_SELF" in log.lines)
        assertEquals("the memory is kept in between", 1, answers)
    }

    @Test
    fun geminiNanoAskedToTranslateItselfKeepsItsAnswerWhenOnlyTheTranslationIsRefused() = runTest {
        val gemini = FakeModel(
            answer = { n ->
                when (n) {
                    1 -> flowOf("Meaning: to understand\nNuance: casual")
                    2 -> flow { throw IllegalStateException("AICore is BUSY") }
                    else -> flowOf("Meaning: 分かる\nNuance: くだけた")
                }
            },
        )
        val updates = Explainer(gemini, ModelGate(), log)
            .explain("get it", "I got it.", answerIn = LookupLanguage.JAPANESE, geminiPath = AnswerPath.ENGLISH_SELF)
            .toList()

        assertEquals(ExplainUpdate.Asking(LookupSource.GeminiNano, LookupLanguage.JAPANESE), updates.first())
        assertEquals(ExplainUpdate.Text("Meaning: 分かる\nNuance: くだけた"), updates.last())
        assertEquals("explained once, translated twice", 3, gemini.prompts.size)
        assertEquals(gemini.prompts[1], gemini.prompts[2])
        assertTrue(log.lines.toString(), "I Answer path for Gemini Nano: ENGLISH_SELF" in log.lines)
    }

    @Test
    fun anEnglishLookupIsAskedOnceWhateverThePath() = runTest {
        val local = FakeModel(answerPath = AnswerPath.ENGLISH_SELF)
        Explainer(FakeModel(LanguageModel.Availability.UNAVAILABLE), ModelGate(), log, local = { local })
            .explain("hang", "get the hang", answerIn = LookupLanguage.ENGLISH).toList()
        assertEquals(1, local.prompts.size)
    }
}
