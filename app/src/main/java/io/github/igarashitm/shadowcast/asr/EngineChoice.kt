package io.github.igarashitm.shadowcast.asr

/** The transcription engine setting (#40), replacing "Use Gemini Nano if available" (#30). */
enum class Engine(val key: String, val label: String) {
    AUTOMATIC("automatic", "Automatic"),
    PARAKEET("parakeet", "Parakeet"),
    ML_KIT_BASIC("mlkit-basic", "ML Kit Basic"),
    ;

    companion object {
        fun of(key: String?): Engine? = entries.firstOrNull { it.key == key }
    }
}

/** What transcribes the next episode. */
sealed interface EngineDecision {
    /**
     * Whether this engine needs the RECORD_AUDIO permission. Android's speech recognizer, which
     * ML Kit uses, requires it even for audio files; Parakeet reads the decoded audio itself, so
     * with it Shadowcast never asks for the microphone.
     */
    val needsRecordAudio: Boolean

    /** ML Kit with Gemini Nano (Advanced), falling back to Basic by itself. */
    data object Advanced : EngineDecision {
        override val needsRecordAudio = true
    }

    data class Parakeet(val model: AsrModel) : EngineDecision {
        override val needsRecordAudio = false
    }

    /** ML Kit Basic; [offerModel] when the user should be asked to download a Parakeet model. */
    data class Basic(val reason: String, val offerModel: Boolean) : EngineDecision {
        override val needsRecordAudio = true
    }
}

object EngineChoice {
    /**
     * Automatic prefers Gemini Nano's Advanced recognition where the device has it, then
     * Parakeet, then Basic until a model is downloaded. Advanced was never measured against
     * Parakeet (the benchmark device has no Gemini Nano), so the choice is logged for comparison.
     */
    suspend fun decide(engine: Engine, advancedAvailable: suspend () -> Boolean, installed: AsrModel?): EngineDecision =
        when (engine) {
            Engine.ML_KIT_BASIC -> EngineDecision.Basic("ML Kit Basic is chosen in Settings", offerModel = false)

            Engine.PARAKEET -> installed?.let { EngineDecision.Parakeet(it) }
                ?: EngineDecision.Basic("no Parakeet model is downloaded yet", offerModel = true)

            Engine.AUTOMATIC -> when {
                advancedAvailable() -> EngineDecision.Advanced
                installed != null -> EngineDecision.Parakeet(installed)
                else -> EngineDecision.Basic("no Parakeet model is downloaded yet", offerModel = true)
            }
        }

    /**
     * The model to transcribe with: the [chosen] one when downloaded, else whichever Parakeet model
     * is, larger first; null when none is.
     */
    fun installed(chosen: AsrModel?, downloaded: (AsrModel) -> Boolean): AsrModel? =
        chosen?.takeIf(downloaded) ?: AsrModels.PARAKEET.firstOrNull(downloaded)
}
