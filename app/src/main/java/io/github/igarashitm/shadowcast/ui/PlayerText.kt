package io.github.igarashitm.shadowcast.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.asr.AsrModel
import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.asr.ModelAdvisor
import io.github.igarashitm.shadowcast.audio.NoAudioTrackException
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.lookup.AnswerNote
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupMessage
import io.github.igarashitm.shadowcast.lookup.PronunciationItem
import io.github.igarashitm.shadowcast.transcript.PublisherTranscript
import io.github.igarashitm.shadowcast.transcript.TranscriptionError
import io.github.igarashitm.shadowcast.transcript.TranscriptionException
import java.text.NumberFormat
import java.util.Locale

/**
 * The player's words for the reasons the plain-Kotlin packages give (#64): transcription errors,
 * lookup messages and notes, and the model advice. Language names are put in the device's
 * language when the text is made.
 */
internal object PlayerText {
    fun languageName(code: String): String = Languages.displayName(code)

    fun languageName(language: LookupLanguage): String = languageName(language.code)

    /** Seconds of work per second of audio, or a memory size in GB: one digit after the point, as the locale writes it. */
    fun oneDecimal(value: Double, locale: Locale = Locale.getDefault()): String =
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 1
            maximumFractionDigits = 1
        }.format(value)

    private fun gigabytes(bytes: Long): UiText = UiText.of(R.string.player_gigabytes, oneDecimal(bytes / 1e9))

    /** Why a transcription failed: our words for the reasons we know, the error's own message otherwise. */
    fun failure(e: Throwable): UiText = when (e) {
        is TranscriptionException -> error(e.error)
        is NoAudioTrackException -> UiText.of(R.string.player_error_no_audio_track)
        else -> UiText.Raw(e.message ?: e.javaClass.simpleName)
    }

    fun error(error: TranscriptionError): UiText = when (error) {
        is TranscriptionError.RecognizerUnavailable ->
            UiText.of(R.string.player_error_recognizer_unavailable, error.statuses)

        is TranscriptionError.SpeechModelDownloadFailed ->
            UiText.of(R.string.player_error_speech_model_download, error.mode, error.detail)

        is TranscriptionError.RecognizerLost -> UiText.of(
            R.string.player_error_recognizer_lost,
            error.mode,
            error.status,
        )

        is TranscriptionError.KeepsFailing -> UiText.of(R.string.player_error_keeps_failing, error.error)

        is TranscriptionError.ModelLoadFailed -> UiText.of(R.string.player_error_model_load, error.model, error.detail)

        is TranscriptionError.NoEngine -> UiText.of(R.string.player_error_no_engine, languageName(error.language))
    }

    fun lookup(message: LookupMessage): UiText = when (message) {
        LookupMessage.GeminiOff -> UiText.of(R.string.player_lookup_gemini_off)

        LookupMessage.GeminiDownloadFailed -> UiText.of(R.string.player_lookup_gemini_download_failed)

        LookupMessage.GeminiUnavailable -> UiText.of(R.string.player_lookup_gemini_unavailable)

        LookupMessage.GeminiBusy -> UiText.of(R.string.player_lookup_gemini_busy)

        LookupMessage.GeminiNotResponding -> UiText.of(R.string.player_lookup_gemini_not_responding)

        LookupMessage.OnDeviceModelFailed -> UiText.of(R.string.player_lookup_on_device_failed)

        is LookupMessage.TranslationDownloadFailed ->
            UiText.of(R.string.player_lookup_translation_download_failed, languageName(message.language))

        is LookupMessage.Failed -> UiText.of(R.string.player_lookup_failed, message.detail)
    }

    /** Why Standard is the recommended model; the same on every device. */
    fun recommendation(): UiText = UiText.of(
        R.string.player_advice_standard,
        Formats.megabytes(AsrModels.PARAKEET_SMALL.bytes),
        Formats.megabytes(AsrModels.PARAKEET_LARGE.bytes),
    )

    fun caution(caution: ModelAdvisor.Caution): UiText = when (caution) {
        is ModelAdvisor.Caution.LowMemory ->
            UiText.of(R.string.player_advice_low_memory, gigabytes(caution.memoryBytes))

        is ModelAdvisor.Caution.Slow -> UiText.of(
            if (caution.measured) R.string.player_advice_slow_measured else R.string.player_advice_slow_predicted,
            oneDecimal(caution.rtf),
        )
    }

    fun pronunciation(item: PronunciationItem): UiText {
        val what = item.ipa?.let(UiText::Raw) ?: UiText.of(R.string.player_pitch_accent, item.accent.orEmpty())
        return if (item.regions.isEmpty()) {
            what
        } else {
            UiText.of(R.string.player_pronunciation_regions, what, item.regions.joinToString(", "))
        }
    }

    fun modelTitle(model: AsrModel): UiText = UiText.of(
        if (model == AsrModels.PARAKEET_LARGE) R.string.player_model_high_accuracy else R.string.player_model_standard,
    )
}

/** What the user calls a Parakeet model: "High accuracy" or "Standard". */
@Composable
fun modelTitle(model: AsrModel): String = PlayerText.modelTitle(model).asString()

/** Size and what the model is good at, for the prompt and Settings. */
@Composable
fun modelDetail(model: AsrModel): String = stringResource(R.string.common_megabytes, Formats.megabytes(model.bytes)) +
    stringResource(R.string.common_separator) +
    stringResource(
        if (model ==
            AsrModels.PARAKEET_LARGE
        ) {
            R.string.player_model_detail_large
        } else {
            R.string.player_model_detail_small
        },
    )

/** Why Standard is recommended, and what speaks against High accuracy on this device, for the prompt and Settings. */
@Composable
fun modelAdvice(caution: ModelAdvisor.Caution?): String {
    val recommendation = PlayerText.recommendation().asString()
    return if (caution == null) {
        recommendation
    } else {
        stringResource(R.string.player_advice_with_caution, recommendation, PlayerText.caution(caution).asString())
    }
}

/** A saved transcript label, e.g. "Publisher (WebVTT)", with our own words in the device's language. */
@Composable
fun transcriptLabel(label: String): String = when {
    label == PublisherTranscript.TIMED_ON_DEVICE -> stringResource(R.string.player_engine_publisher_timed)

    else -> PublisherTranscript.formatLabel(label)?.let { stringResource(R.string.player_engine_publisher, it) }
        ?: label
}

/** The app's own note on a lookup card, in the device's language. */
@Composable
fun AnswerNote.asString(): String = when (this) {
    is AnswerNote.NotValidated -> stringResource(
        R.string.player_lookup_not_validated,
        PlayerText.languageName(language),
    )

    is AnswerNote.NotTranslated ->
        PlayerText.lookup(LookupMessage.TranslationDownloadFailed(language)).asString()

    AnswerNote.AskedGemini -> stringResource(R.string.player_lookup_asked_gemini)

    is AnswerNote.Pronunciations -> {
        LocalConfiguration.current
        val context = LocalContext.current
        items.joinToString(" · ") { PlayerText.pronunciation(it).resolve(context) }
    }
}
