package io.github.igarashitm.shadowcast.asr

import io.github.igarashitm.shadowcast.language.LanguageFeatures
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.language.MlKitLocales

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

    /** ML Kit with Gemini Nano (Advanced) in [language]'s locale, falling back to Basic by itself. */
    data class Advanced(val language: String = Languages.ENGLISH) : EngineDecision {
        override val needsRecordAudio = true
    }

    data class Parakeet(val model: AsrModel) : EngineDecision {
        override val needsRecordAudio = false
    }

    /** ML Kit Basic in [language]'s locale; [offerModel] when the user should be asked to download a Parakeet model. */
    data class Basic(val reason: String, val offerModel: Boolean, val language: String = Languages.ENGLISH) :
        EngineDecision {
        override val needsRecordAudio = true
    }

    /** No on-device engine handles [language] yet; [message] says so to the user. */
    data class Unavailable(val language: String, val message: String) : EngineDecision {
        override val needsRecordAudio = false
    }
}

object EngineChoice {
    /**
     * For English, Automatic prefers Gemini Nano's Advanced recognition where the device has it,
     * then Parakeet, then Basic until a model is downloaded. Advanced was never measured against
     * Parakeet (the benchmark device has no Gemini Nano), so the choice is logged for comparison.
     *
     * For other languages Parakeet is never used, as its models know only English (#59): ML Kit
     * Advanced where it supports the language, else Basic where its table lists it ([MlKitLocales]),
     * else no engine until #60 adds one. Choosing Parakeet in Settings then means ML Kit for those
     * episodes, and the reason is logged.
     */
    suspend fun decide(
        engine: Engine,
        advancedAvailable: suspend (String) -> Boolean,
        installed: AsrModel?,
        language: String = Languages.ENGLISH,
    ): EngineDecision {
        if (language != Languages.ENGLISH) return decideOther(engine, advancedAvailable, language)
        return when (engine) {
            Engine.ML_KIT_BASIC -> EngineDecision.Basic("ML Kit Basic is chosen in Settings", offerModel = false)

            Engine.PARAKEET -> installed?.let { EngineDecision.Parakeet(it) }
                ?: EngineDecision.Basic("no Parakeet model is downloaded yet", offerModel = true)

            Engine.AUTOMATIC -> when {
                advancedAvailable(language) -> EngineDecision.Advanced(language)
                installed != null -> EngineDecision.Parakeet(installed)
                else -> EngineDecision.Basic("no Parakeet model is downloaded yet", offerModel = true)
            }
        }
    }

    private suspend fun decideOther(
        engine: Engine,
        advancedAvailable: suspend (String) -> Boolean,
        language: String,
    ): EngineDecision {
        val name = Languages.englishName(language)
        val basic = if (MlKitLocales.basic(language)) {
            EngineDecision.Basic(
                if (engine == Engine.PARAKEET) LanguageFeatures.parakeetReason(language) else "it supports $name",
                offerModel = false,
                language = language,
            )
        } else {
            null
        }
        val advanced = engine != Engine.ML_KIT_BASIC && MlKitLocales.advanced(language) && advancedAvailable(language)
        return when {
            advanced -> EngineDecision.Advanced(language)

            basic != null -> basic

            else -> EngineDecision.Unavailable(
                language,
                "On-device transcription isn't available for $name yet. You can still play the episode; a " +
                    "$name engine is planned.",
            )
        }
    }

    /**
     * The model to transcribe with: the [chosen] one when downloaded, else whichever Parakeet model
     * is, larger first; null when none is.
     */
    fun installed(chosen: AsrModel?, downloaded: (AsrModel) -> Boolean): AsrModel? =
        chosen?.takeIf(downloaded) ?: AsrModels.PARAKEET.firstOrNull(downloaded)
}
