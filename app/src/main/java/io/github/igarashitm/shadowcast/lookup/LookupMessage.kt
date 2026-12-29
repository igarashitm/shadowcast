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

    /** Gemini Nano said it was available but failed; in a device report it did until the phone was restarted. */
    data object GeminiNotResponding : LookupMessage

    /** The downloaded on-device model failed, alone or after Gemini Nano did. */
    data object OnDeviceModelFailed : LookupMessage

    data class TranslationDownloadFailed(val language: LookupLanguage) : LookupMessage

    /** Without Gemini Nano a translation can't stand in, as the expression is already in [language]. */
    data class SameLanguage(val language: LookupLanguage) : LookupMessage

    /** The lookup failed unexpectedly; [detail] is the error's own message, shown as it is. */
    data class Failed(val detail: String) : LookupMessage

    /** No model explains for this reason, so the dictionary or a translation stands in and the card says "Limited". */
    val limits: Boolean
        get() = this == GeminiOff || this == GeminiUnavailable || failure

    /** A model failed rather than being off or missing: worth saying on the card itself, as it can be fixed. */
    val failure: Boolean
        get() = this == GeminiNotResponding || this == OnDeviceModelFailed
}

/**
 * The app's own note on a lookup card (#64), shown in place of an answer line's text, which stays
 * empty: the sheet words it in the device's language. Note lines have no language, so their words
 * can't be selected.
 */
sealed interface AnswerNote {
    /** Gemini Nano isn't validated for [language] (a code), so its explanation may be unreliable. */
    data class NotValidated(val language: String) : AnswerNote

    /** A dictionary entry's pronunciations, joined into one line. */
    data class Pronunciations(val items: List<PronunciationItem>) : AnswerNote

    /** The model's answer was stopped because the lookup went to Gemini (#89), in place of a half answer. */
    data object AskedGemini : AnswerNote
}

/**
 * One pronunciation of a dictionary entry: its [ipa], or else its pitch-accent type [accent], with
 * the [regions] it was recorded for (accent tags such as "General-American" shortened to "US").
 */
data class PronunciationItem(val ipa: String?, val accent: String?, val regions: List<String>)
