package io.github.igarashitm.shadowcast.ui

import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.asr.ModelAdvisor
import io.github.igarashitm.shadowcast.audio.NoAudioTrackException
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupMessage
import io.github.igarashitm.shadowcast.lookup.PronunciationItem
import io.github.igarashitm.shadowcast.transcript.TranscriptionError
import io.github.igarashitm.shadowcast.transcript.TranscriptionException
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerTextTest {
    private val transcriptionErrors = listOf(
        TranscriptionError.RecognizerUnavailable("basic: unavailable"),
        TranscriptionError.SpeechModelDownloadFailed("basic", "no network"),
        TranscriptionError.RecognizerLost("basic", "error 13"),
        TranscriptionError.KeepsFailing("timeout"),
        TranscriptionError.ModelLoadFailed("Standard", "out of memory"),
        TranscriptionError.NoEngine("fr"),
    )

    private val lookupMessages = listOf(
        LookupMessage.GeminiOff,
        LookupMessage.GeminiDownloadFailed,
        LookupMessage.GeminiUnavailable,
        LookupMessage.GeminiBusy,
        LookupMessage.GeminiNotResponding,
        LookupMessage.OnDeviceModelFailed,
        LookupMessage.TranslationDownloadFailed(LookupLanguage.JAPANESE),
        LookupMessage.Failed("boom"),
    )

    private val cautions = listOf(
        ModelAdvisor.Caution.LowMemory(3_000_000_000),
        ModelAdvisor.Caution.Slow(1.25, measured = true),
        ModelAdvisor.Caution.Slow(1.25, measured = false),
    )

    @Test
    fun everyMessageGetsTheArgumentsItsTranslationsShow() {
        for (error in transcriptionErrors) StringResources.assertFits(PlayerText.error(error))
        for (message in lookupMessages) StringResources.assertFits(PlayerText.lookup(message))
        for (caution in cautions) StringResources.assertFits(PlayerText.caution(caution))
        StringResources.assertFits(PlayerText.recommendation())
        StringResources.assertFits(PlayerText.pronunciation(PronunciationItem(null, "0", listOf("Tokyo"))))
    }

    @Test
    fun aFailureIsExplainedInOurWordsWhenWeKnowTheReason() {
        val known = TranscriptionError.KeepsFailing("timeout")
        assertEquals(PlayerText.error(known), PlayerText.failure(TranscriptionException(known, "keeps failing")))
        assertEquals(UiText.of(R.string.player_error_no_audio_track), PlayerText.failure(NoAudioTrackException()))
        assertEquals(UiText.Raw("disk full"), PlayerText.failure(IllegalStateException("disk full")))
        assertEquals(UiText.Raw("IllegalStateException"), PlayerText.failure(IllegalStateException()))
    }

    @Test
    fun numbersHaveOneDecimalAsTheLocaleWritesThem() {
        assertEquals("1.3", PlayerText.oneDecimal(1.26, Locale.US))
        assertEquals("2.0", PlayerText.oneDecimal(2.0, Locale.US))
        assertEquals("1,3", PlayerText.oneDecimal(1.26, Locale.GERMANY))
    }

    @Test
    fun theCautionSaysWhetherTheSpeedWasMeasuredOrPredicted() {
        fun name(caution: ModelAdvisor.Caution) = StringResources.name((PlayerText.caution(caution) as UiText.Res).id)

        assertEquals("player_advice_slow_measured", name(ModelAdvisor.Caution.Slow(1.5, measured = true)))
        assertEquals("player_advice_slow_predicted", name(ModelAdvisor.Caution.Slow(1.5, measured = false)))
    }

    @Test
    fun aPronunciationShowsItsIpaOrPitchAccentAndItsRegions() {
        assertEquals(UiText.Raw("/ɡɛt/"), PlayerText.pronunciation(PronunciationItem("/ɡɛt/", null, emptyList())))
        assertEquals(
            UiText.of(R.string.player_pronunciation_regions, UiText.Raw("/ɡɛt/"), "US, UK"),
            PlayerText.pronunciation(PronunciationItem("/ɡɛt/", null, listOf("US", "UK"))),
        )
        assertEquals(
            UiText.of(R.string.player_pitch_accent, "0"),
            PlayerText.pronunciation(PronunciationItem(null, "0", emptyList())),
        )
    }

    @Test
    fun theLargeParakeetModelIsHighAccuracy() {
        assertEquals(UiText.of(R.string.player_model_high_accuracy), PlayerText.modelTitle(AsrModels.PARAKEET_LARGE))
        assertEquals(UiText.of(R.string.player_model_standard), PlayerText.modelTitle(AsrModels.PARAKEET_SMALL))
    }
}
