package io.github.igarashitm.shadowcast.asr

import android.net.Uri
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.speaker.SpeakerLabeling
import io.github.igarashitm.shadowcast.transcript.ResumePoint
import io.github.igarashitm.shadowcast.transcript.Transcriber
import io.github.igarashitm.shadowcast.transcript.TranscriptionError
import io.github.igarashitm.shadowcast.transcript.TranscriptionException
import io.github.igarashitm.shadowcast.transcript.TranscriptionPause
import io.github.igarashitm.shadowcast.transcript.TranscriptionUpdate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/**
 * The transcriber the app uses (#40): picks ML Kit Advanced, Parakeet or ML Kit Basic for each
 * episode by the engine setting ([EngineChoice]) and hands the work to it, so ML Kit and Parakeet
 * stay interchangeable behind [Transcriber]. [onOffer] is called when the user should be asked to
 * download a Parakeet model, with the ML Kit engine that transcribes meanwhile: nothing waits for
 * the answer. Nothing starts during a [pause], and the engine is chosen after it.
 */
class EngineTranscriber(
    private val engine: () -> Engine,
    private val installed: () -> AsrModel?,
    private val advancedAvailable: suspend (String) -> Boolean,
    private val advanced: Transcriber,
    private val basic: Transcriber,
    private val parakeet: (AsrModel) -> Transcriber,
    private val onOffer: (EngineDecision) -> Unit,
    private val pause: TranscriptionPause = TranscriptionPause(),
) : Transcriber {
    override fun transcribe(
        audio: Uri,
        resume: ResumePoint,
        names: List<String>,
        speakers: SpeakerLabeling?,
        language: String,
    ): Flow<TranscriptionUpdate> = pause.gated(chosen(audio, resume, names, speakers, language))

    private fun chosen(
        audio: Uri,
        resume: ResumePoint,
        names: List<String>,
        speakers: SpeakerLabeling?,
        language: String,
    ): Flow<TranscriptionUpdate> = flow {
        val setting = engine()
        val decision = decision(language)
        EngineChoice.fallbackReason(setting, decision, language)?.let {
            DebugLog.w(TAG, "Engine ${setting.label}: $it")
        }
        val chosen = when (decision) {
            is EngineDecision.Advanced -> {
                DebugLog.i(
                    TAG,
                    "Engine ${setting.label}: Gemini Nano (Advanced) is available for $language, using ML Kit",
                )
                if (decision.offerModel) onOffer(decision)
                advanced
            }

            is EngineDecision.Parakeet -> {
                DebugLog.i(TAG, "Engine ${setting.label}: using ${decision.model.name}")
                parakeet(decision.model)
            }

            is EngineDecision.Basic -> {
                DebugLog.i(TAG, "Engine ${setting.label}: using ML Kit Basic, as ${decision.reason}")
                if (decision.offerModel) onOffer(decision)
                basic
            }

            is EngineDecision.Unavailable -> {
                DebugLog.w(TAG, "Engine ${setting.label}: nothing transcribes ${decision.language} on this device")
                throw TranscriptionException(
                    TranscriptionError.NoEngine(decision.language),
                    "On-device transcription isn't available for ${decision.language} yet",
                )
            }
        }
        emitAll(chosen.transcribe(audio, resume, names, speakers, language))
    }

    /** What would transcribe now, without starting anything; e.g. to know whether RECORD_AUDIO is needed. */
    suspend fun decision(language: String = Languages.ENGLISH): EngineDecision =
        EngineChoice.decide(engine(), advancedAvailable, installed(), language)

    private companion object {
        const val TAG = "Transcription"
    }
}
