package io.github.igarashitm.shadowcast.asr

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.speaker.SpeakerLabeling
import io.github.igarashitm.shadowcast.transcript.ResumePoint
import io.github.igarashitm.shadowcast.transcript.Transcriber
import io.github.igarashitm.shadowcast.transcript.TranscriptionUpdate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Which engine an episode is handed to, and when a Parakeet model is offered meanwhile (#92). */
@RunWith(AndroidJUnit4::class)
class EngineTranscriberTest {
    private class Named(private val name: String) : Transcriber {
        override fun transcribe(
            audio: Uri,
            resume: ResumePoint,
            names: List<String>,
            speakers: SpeakerLabeling?,
            language: String,
        ): Flow<TranscriptionUpdate> = flowOf(TranscriptionUpdate.Started(0, name))
    }

    private val offers = mutableListOf<EngineDecision>()

    private fun transcriber(installed: AsrModel?, geminiNano: Boolean) = EngineTranscriber(
        engine = { Engine.AUTOMATIC },
        installed = { installed },
        advancedAvailable = { geminiNano },
        advanced = Named("advanced"),
        basic = Named("basic"),
        parakeet = { Named(it.id) },
        onOffer = { offers += it },
    )

    private suspend fun EngineTranscriber.engineFor(language: String): String =
        (transcribe(Uri.EMPTY, ResumePoint.START, language = language).first() as TranscriptionUpdate.Started).engine

    @Test
    fun geminiNanoTranscribesWhileAModelIsOffered() = runTest {
        assertEquals("advanced", transcriber(installed = null, geminiNano = true).engineFor("en"))
        assertEquals(listOf(EngineDecision.Advanced("en", offerModel = true)), offers)
    }

    @Test
    fun aDownloadedModelIsUsedForEnglishOnly() = runTest {
        val transcriber = transcriber(AsrModels.PARAKEET_SMALL, geminiNano = true)
        assertEquals(AsrModels.PARAKEET_SMALL.id, transcriber.engineFor("en"))
        assertEquals("advanced", transcriber.engineFor("ja"))
        assertEquals(emptyList<EngineDecision>(), offers)
    }

    @Test
    fun otherLanguagesOfferNoModel() = runTest {
        assertEquals("advanced", transcriber(installed = null, geminiNano = true).engineFor("ja"))
        assertEquals(emptyList<EngineDecision>(), offers)
    }
}
