package io.github.igarashitm.shadowcast.language

import io.github.igarashitm.shadowcast.feed.ShowFilters
import java.util.Locale

/**
 * The language an episode is spoken in (#59), the one source of truth for everything that depends
 * on it: the recognizer locale, the engine, lookups, translation and name correction. Languages
 * are base tags ("en", "ja"); regions only matter for the recognizer ([recognizerLocale]).
 */
object Languages {
    const val ENGLISH = "en"
    const val JAPANESE = "ja"

    /** The study languages offered in Settings: the ones the owner can check (#44). */
    val STUDY = listOf(ENGLISH, JAPANESE)

    /**
     * The episode's language: the user's choice for the podcast, else their choice for an opened
     * file, else the feed's `<language>`, else the study language. Feeds that state no language
     * thereby keep the study language, which is English for everyone who used the app before #59.
     */
    fun resolve(podcastOverride: String?, fileOverride: String?, feedLanguage: String?, studyLanguage: String): String =
        ShowFilters.baseLanguage(podcastOverride)
            ?: ShowFilters.baseLanguage(fileOverride)
            ?: ShowFilters.baseLanguage(feedLanguage)
            ?: ShowFilters.baseLanguage(studyLanguage)
            ?: ENGLISH

    /**
     * The locale ML Kit recognizes [language] with: the region its speech recognition table lists
     * for it (en-US, ja-JP, …), or the bare language when it lists none, which ML Kit then reports
     * as unavailable.
     */
    fun recognizerLocale(language: String): Locale =
        (MlKitLocales.ADVANCED + MlKitLocales.BASIC).firstOrNull { it.language == language }
            ?: Locale.forLanguageTag(language)

    /** How a language is shown in its own script: "English", "日本語". */
    fun nativeName(language: String): String =
        Locale.forLanguageTag(language).let { it.getDisplayLanguage(it) }.replaceFirstChar { it.titlecase() }

    /** A language's English name, for log lines: "Japanese". */
    fun englishName(language: String): String = ShowFilters.languageName(language)

    /**
     * A language's name in [locale], for messages (#64): "Japanese" in English, 「日本語」 in Japanese.
     * Falls back to the code for a language the platform has no name for.
     */
    fun displayName(language: String, locale: Locale = Locale.getDefault()): String =
        Locale.forLanguageTag(language).getDisplayLanguage(locale).ifEmpty { language }
}

/**
 * The locales ML Kit GenAI Speech Recognition lists per mode, from the "Supported languages" table
 * of developers.google.com/ml-kit/genai/speech-recognition/android (alpha, read on 2026-11-28).
 * There is no API to ask a device which locales it supports, so this table decides what is tried,
 * and the status check on the device has the last word. Mandarin's cmn-Hans-CN and cmn-Hant-TW
 * are left out until a Chinese study language needs them. Most Basic locales are beta, ja-JP
 * included ("may have a slightly higher word error rate"); Advanced lists ja-JP without beta.
 */
object MlKitLocales {
    val ADVANCED: List<Locale> = listOf(
        "ar-SA", "da-DK", "de-DE", "en-US", "es-ES", "fr-FR", "hi-IN", "id-ID", "it-IT", "ja-JP", "ko-KR",
        "nl-NL", "pl-PL", "pt-PT", "ru-RU", "sv-SE", "th-TH", "tr-TR", "vi-VN",
    ).map(Locale::forLanguageTag)

    val BASIC: List<Locale> = listOf(
        "de-DE", "en-US", "es-ES", "fr-FR", "hi-IN", "it-IT", "ja-JP", "ko-KR", "pl-PL", "pt-BR", "ru-RU",
        "tr-TR", "vi-VN",
    ).map(Locale::forLanguageTag)

    fun advanced(language: String): Boolean = ADVANCED.any { it.language == language }

    fun basic(language: String): Boolean = BASIC.any { it.language == language }
}

/**
 * Which features work for a language (#59). Several were built for English and would do harm
 * elsewhere, so they switch off with a reason the user sees where they'd expect the feature.
 */
object LanguageFeatures {
    /**
     * Name correction has a matcher for English (sound keys and a common-word list, #22, #45) and
     * for Japanese (readings, #63); on other languages the English one would "fix" words into
     * names, so it's off there.
     */
    fun nameCorrection(language: String): Boolean = language == Languages.ENGLISH || language == Languages.JAPANESE

    /** The Parakeet models are trained on English only (#40). */
    fun parakeet(language: String): Boolean = language == Languages.ENGLISH

    /**
     * Whether Gemini Nano's explanations of an expression in [language] can be trusted. English and
     * Korean are the languages Google has named as validated for Gemini Nano prompts (as recorded
     * in #59; the Prompt API page itself, read on 2026-11-28, lists no languages); for others the
     * explanation is still shown, as it is often useful, but marked as possibly unreliable, with
     * the on-device translation of the expression next to it as a check. Routing such lookups to
     * translation only would lose the meaning in context and the example, the point of a lookup.
     */
    fun geminiValidated(language: String): Boolean = language in GEMINI_VALIDATED

    fun parakeetReason(language: String) =
        "Parakeet only supports English, so this ${Languages.englishName(language)} episode uses ML Kit."

    fun nameCorrectionReason(language: String) =
        "Name correction is off: it only works for English and Japanese, not ${Languages.englishName(language)}."

    /**
     * Whether the player notes under the episode that features are off for its language, so their
     * absence isn't a surprise: every language but English.
     */
    fun limited(language: String): Boolean = language != Languages.ENGLISH

    private val GEMINI_VALIDATED = setOf(Languages.ENGLISH, "ko")
}
