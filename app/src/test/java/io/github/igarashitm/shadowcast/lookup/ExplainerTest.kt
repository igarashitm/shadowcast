package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.debug.RecordingLogger
import kotlinx.coroutines.flow.Flow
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

    private fun explain(model: LanguageModel) =
        Explainer(model, ModelGate(), log, clock = { 0L }).explain("get the hang of it", "You'll get the hang of it.")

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
        assertTrue((updates[1] as ExplainUpdate.Unavailable).reason.contains("download failed"))
        assertTrue(model.prompts.isEmpty())
    }

    @Test
    fun unavailableModelIsReported() = runTest {
        val model = FakeModel(availability = LanguageModel.Availability.UNAVAILABLE)
        val update = explain(model).toList().single()

        assertTrue((update as ExplainUpdate.Unavailable).reason.contains("isn't available"))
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
        assertTrue((updates.single() as ExplainUpdate.Unavailable).reason.contains("busy"))
    }

    @Test
    fun otherErrorsAreThrown() = runTest {
        val model = FakeModel(answer = { flow { throw IllegalArgumentException("bad request") } })
        try {
            explain(model).toList()
            fail("expected the error")
        } catch (e: IllegalArgumentException) {
            assertEquals("bad request", e.message)
        }
        assertEquals(1, model.prompts.size)
    }

    @Test
    fun turnedOffNeverCallsModel() = runTest {
        val model = FakeModel()
        val update = Explainer(model, ModelGate(), log, enabled = { false }).explain("hang", "get the hang").toList()

        assertTrue((update.single() as ExplainUpdate.Unavailable).reason.contains("turned off in Settings. Turn on"))
        assertTrue(model.prompts.isEmpty())
        assertEquals(0, model.downloads)
    }
}
