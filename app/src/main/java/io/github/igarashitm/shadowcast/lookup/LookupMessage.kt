package io.github.igarashitm.shadowcast.lookup

/**
 * Why a lookup has no answer, as a reason rather than text (#64): this package has no Android
 * resources, so the lookup sheet words it in the device's language.
 */
sealed interface LookupMessage {
    /** Lookups use Gemini Nano, which is turned off in Settings. */
    data object GeminiOff : LookupMessage

    data object GeminiDownloadFailed : LookupMessage

    data object GeminiUnavailable : LookupMessage

    /** AICore stayed busy, probably with another app, through every retry. */
    data object GeminiBusy : LookupMessage

    data class TranslationDownloadFailed(val language: LookupLanguage) : LookupMessage

    /** [reason], and a translation can't stand in, as the expression is already in [language]. */
    data class SameLanguage(val reason: LookupMessage, val language: LookupLanguage) : LookupMessage

    /** The lookup failed unexpectedly; [detail] is the error's own message, shown as it is. */
    data class Failed(val detail: String) : LookupMessage
}

/**
 * The app's own note on a lookup card (#64), shown in place of an answer line's text, which stays
 * empty: the sheet words it in the device's language. Note lines have no language, so their words
 * can't be selected.
 */
sealed interface AnswerNote {
    /** Gemini Nano isn't validated for [language] (a code), so its explanation may be unreliable. */
    data class NotValidated(val language: String) : AnswerNote

    /** Without Gemini Nano, only a machine translation is shown, because of [reason]. */
    data class MachineTranslationOnly(val reason: LookupMessage) : AnswerNote

    /** A dictionary entry's pronunciations, joined into one line. */
    data class Pronunciations(val items: List<PronunciationItem>) : AnswerNote
}

/**
 * One pronunciation of a dictionary entry: its [ipa], or else its pitch-accent type [accent], with
 * the [regions] it was recorded for (accent tags such as "General-American" shortened to "US").
 */
data class PronunciationItem(val ipa: String?, val accent: String?, val regions: List<String>)
