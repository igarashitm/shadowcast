package io.github.igarashitm.shadowcast.ai

/**
 * Which on-device model explains lookups on devices without Gemini Nano (#43), as plain rules over
 * the catalogue, so they're tested on the JVM. There is one general model for all languages; a
 * model better for one language is only suggested when that language comes up, never switched to
 * silently.
 */
object LlmChoice {
    /**
     * Total memory below which the default model (Gemma 4 E2B: a 2.6 GB file, about 1.5 GB in use)
     * doesn't fit beside Android and the app; such a device gets the light model. Android reports
     * less than the nominal size (a 4 GB device about 3.7 GB, a 6 GB one about 5.5 GB), so a 4 GB
     * tablet such as the TB336FU is below it and a 6 GB phone above.
     */
    const val DEFAULT_MIN_MEMORY = 5L * 1024 * 1024 * 1024

    /** Generation speed below which the default model is too slow to wait for: a 90-token answer in over 20 s. */
    const val DEFAULT_MIN_TOKENS_PER_SECOND = 4.5

    enum class Reason { FITS, LOW_MEMORY, SLOW }

    data class Advice(val model: LlmModel, val reason: Reason)

    /**
     * The general model for a device with [totalMemory] bytes, given the default model's
     * [measuredTokensPerSecond] when a lookup or the benchmark has timed it. Memory decides first,
     * then speed, as for Parakeet (#40).
     */
    fun advise(
        totalMemory: Long,
        measuredTokensPerSecond: Double? = null,
        catalogue: List<LlmModel> = LlmModels.OFFERED,
    ): Advice {
        val default = catalogue.first { it.role == LlmModel.Role.DEFAULT }
        val light = catalogue.firstOrNull { it.role == LlmModel.Role.LIGHT } ?: return Advice(default, Reason.FITS)
        return when {
            totalMemory < DEFAULT_MIN_MEMORY -> Advice(light, Reason.LOW_MEMORY)

            measuredTokensPerSecond != null && measuredTokensPerSecond < DEFAULT_MIN_TOKENS_PER_SECOND -> Advice(
                light,
                Reason.SLOW,
            )

            else -> Advice(default, Reason.FITS)
        }
    }

    /**
     * The installed model to explain an expression in [language] with: a model made for that
     * language if one is installed, else the [chosen] general model, else any installed general
     * model; null when none is installed.
     */
    fun forLookup(
        language: String,
        chosen: String?,
        installed: Set<String>,
        catalogue: List<LlmModel> = LlmModels.OFFERED,
    ): LlmModel? {
        val ready = catalogue.filter { it.id in installed }
        return ready.firstOrNull { it.role == LlmModel.Role.LANGUAGE && language in it.languages }
            ?: ready.firstOrNull { it.id == chosen && it.role != LlmModel.Role.LANGUAGE }
            ?: ready.firstOrNull { it.role == LlmModel.Role.DEFAULT || it.role == LlmModel.Role.LIGHT }
    }

    /** A model the lookup card offers to download. */
    sealed interface Offer {
        val model: LlmModel

        /** No general model is installed yet: the first lookup offers [model], with its size. */
        data class FirstUse(override val model: LlmModel) : Offer

        /** A model better for [language] than the general one, which the user can choose to download. */
        data class BetterFor(override val model: LlmModel, val language: String) : Offer

        /** The model that translates the sentence of a Japanese lookup (#93). */
        data class Translator(override val model: LlmModel) : Offer
    }

    /** Key under which a declined [Offer.Translator] is remembered. */
    const val TRANSLATOR = "translator"

    /**
     * What a lookup that [LlmModels.CAT] would translate offers: CAT, or nothing once it's
     * [installed] or was declined ([dismissed]). Not a general model instead, whose Japanese
     * answers weren't usable on the devices this is for.
     */
    fun offerTranslator(installed: Set<String>, dismissed: Set<String>): Offer? =
        Offer.Translator(LlmModels.CAT).takeIf { it.model.id !in installed && TRANSLATOR !in dismissed }

    /** The key under which declining [offer] is remembered. */
    fun declineKey(offer: Offer): String = when (offer) {
        is Offer.FirstUse -> FIRST_USE
        is Offer.BetterFor -> offer.language
        is Offer.Translator -> TRANSLATOR
    }

    /** Key under which a declined first-use offer is remembered; a declined language uses its own code. */
    const val FIRST_USE = "*"

    /**
     * What a lookup in [language] offers, if anything: the [chosen] (or [advised]) general model
     * when none is installed, else a model made for [language] that isn't installed. Offers the
     * user declined ([dismissed]: [FIRST_USE] or language codes) aren't made again.
     */
    fun offer(
        language: String,
        chosen: String?,
        advised: LlmModel,
        installed: Set<String>,
        dismissed: Set<String>,
        catalogue: List<LlmModel> = LlmModels.OFFERED,
    ): Offer? {
        val general = catalogue.filter { it.role == LlmModel.Role.DEFAULT || it.role == LlmModel.Role.LIGHT }
        if (general.none { it.id in installed }) {
            if (FIRST_USE in dismissed) return null
            return Offer.FirstUse(general.firstOrNull { it.id == chosen } ?: advised)
        }
        if (language in dismissed) return null
        val better =
            catalogue.firstOrNull { it.role == LlmModel.Role.LANGUAGE && language in it.languages } ?: return null
        return if (better.id in installed) null else Offer.BetterFor(better, language)
    }
}
