package io.github.igarashitm.shadowcast.asr

import io.github.igarashitm.shadowcast.language.LanguageFeatures
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.language.MlKitLocales

/** The transcription engine setting (#40), replacing "Use Gemini Nano if available" (#30). */
enum class Engine(val key: String, val label: String) {
    AUTOMATIC("automatic", "Automatic"),
    PARAKEET("parakeet", "Parakeet"),
    ML_KIT_BASIC("mlkit-basic", "ML Kit Basic"),

    /** Gemini Nano even with a Parakeet model downloaded, to compare them (#92); only with the Debug menu on. */
    GEMINI_NANO("gemini-nano", "Gemini Nano"),
    ;

    companion object {
        /** The engines Settings lists. */
        fun options(debugMenu: Boolean): List<Engine> = entries.filter { debugMenu || it != GEMINI_NANO }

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

    /**
     * ML Kit with Gemini Nano (Advanced) in [language]'s locale, falling back to Basic by itself;
     * [offerModel] when the user should be asked to download a Parakeet model.
     */
    data class Advanced(val language: String = Languages.ENGLISH, val offerModel: Boolean = false) : EngineDecision {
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

    /** No on-device engine handles [language] yet; the player says so. */
    data class Unavailable(val language: String) : EngineDecision {
        override val needsRecordAudio = false
    }
}

object EngineChoice {
    /**
     * For English, Automatic prefers Parakeet once a model is downloaded, then Gemini Nano's Advanced
     * recognition where the device has it, then Basic, offering a model with either of the two (#92).
     * On a Pixel 11 Pro XL and 20 minutes of conversation, both Parakeet models and Advanced agreed
     * on 94-96% of the words, but Parakeet took 20 s (110M) or 90 s (0.6B) against 301 s, and it
     * measures word times, while ML Kit's are estimated.
     *
     * For other languages Parakeet is never used, as its models know only English (#59): ML Kit
     * Advanced where it supports the language, else Basic where its table lists it ([MlKitLocales]),
     * else no engine until #60 adds one. Choosing Parakeet in Settings then means ML Kit for those
     * episodes, and the reason is logged.
     *
     * Choosing Parakeet does what Automatic does until a model is downloaded, too: Basic is the
     * weakest engine (in the same benchmark it left 4 phrases empty and wrote about 400 fewer words
     * than the others), so Gemini Nano goes before it.
     *
     * Choosing Gemini Nano does what Automatic does where the device doesn't have it
     * ([fallbackReason]), and for other languages, where Automatic prefers it anyway.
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

            Engine.GEMINI_NANO -> if (advancedAvailable(language)) {
                EngineDecision.Advanced(language)
            } else {
                automatic(installed, advanced = { false }, language)
            }

            Engine.PARAKEET, Engine.AUTOMATIC -> automatic(installed, advancedAvailable, language)
        }
    }

    private suspend fun automatic(
        installed: AsrModel?,
        advanced: suspend (String) -> Boolean,
        language: String,
    ): EngineDecision = when {
        installed != null -> EngineDecision.Parakeet(installed)
        advanced(language) -> EngineDecision.Advanced(language, offerModel = true)
        else -> EngineDecision.Basic("no Parakeet model is downloaded yet", offerModel = true)
    }

    /**
     * Why [decision] isn't the engine that [engine] asks for, for the log; null when it is, when none
     * was asked for, or when the decision has its own reason (Parakeet replaced by Basic).
     */
    fun fallbackReason(engine: Engine, decision: EngineDecision, language: String): String? = when {
        engine == Engine.GEMINI_NANO && decision !is EngineDecision.Advanced ->
            "Gemini Nano's recognizer isn't available for $language on this device, choosing as Automatic does"

        engine == Engine.PARAKEET && language == Languages.ENGLISH && decision is EngineDecision.Advanced ->
            "Parakeet is chosen, but no model is downloaded yet"

        else -> null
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
            else -> EngineDecision.Unavailable(language)
        }
    }

    /**
     * The model to transcribe with: the [chosen] one when downloaded, else whichever Parakeet model
     * is, larger first; null when none is.
     */
    fun installed(chosen: AsrModel?, downloaded: (AsrModel) -> Boolean): AsrModel? =
        chosen?.takeIf(downloaded) ?: AsrModels.PARAKEET.firstOrNull(downloaded)
}
