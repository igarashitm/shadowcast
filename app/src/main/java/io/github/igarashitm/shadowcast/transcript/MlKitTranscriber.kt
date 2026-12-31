package io.github.igarashitm.shadowcast.transcript

import android.content.Context
import android.net.Uri
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizer
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.ai.awaitModelDownload
import io.github.igarashitm.shadowcast.audio.AudioDecoder
import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.audio.PhraseSegmenter
import io.github.igarashitm.shadowcast.audio.Resampler
import io.github.igarashitm.shadowcast.audio.Wav
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.debug.Logger
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.language.Words
import io.github.igarashitm.shadowcast.speaker.SpeakerLabeling
import io.github.igarashitm.shadowcast.speaker.SpeakerTracker
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Transcribes with ML Kit GenAI Speech Recognition: Gemini Nano ("Advanced") where the device
 * supports it, otherwise the classic on-device model ("Basic", Android 12+).
 *
 * ML Kit only reports word timestamps in real-time STREAMING mode, so instead the audio is cut
 * into phrases at pauses and each phrase is recognized in fast ONE_SHOT mode. Phrase start times
 * are measured from the audio; word times inside a phrase are estimated by [WordTimingEstimator].
 */
class MlKitTranscriber(
    private val context: Context,
    private val gate: ModelGate,
    private val useGeminiNano: () -> Boolean = { true },
) : Transcriber {

    override fun transcribe(
        audio: Uri,
        resume: ResumePoint,
        names: List<String>,
        speakers: SpeakerLabeling?,
        language: String,
    ): Flow<TranscriptionUpdate> = flow {
        val locale = Languages.recognizerLocale(language)
        DebugLog.i(TAG, "Transcribe $audio from ${resume.fromMs} ms (segment ${resume.nextSegmentIndex}) in $locale")
        val (client, mode) = openRecognizer(locale)
        val recognizer = Recognizer(client, mode, locale) { Words.spaced(it, language) }
        try {
            ensureModel(client, mode)
            val durationMs = AudioDecoder.durationMs(context, audio)
            DebugLog.i(TAG, "Using ${mode.label}; audio duration $durationMs ms")
            emit(TranscriptionUpdate.Started(durationMs, engine = label(mode, locale)))

            val segmenter = PhraseSegmenter(startMs = resume.fromMs)
            val corrector = NameFixers.create(names, language) { CommonWords.load(context) }
            if (corrector != null) DebugLog.i(TAG, "Watching for ${names.size} names from the episode's metadata")
            val phrases = PhraseTranscriber(
                recognizer,
                gate,
                resume,
                Logger.debugLog(TAG),
                corrector = corrector,
                speakers = speakers,
            )
            AudioDecoder.decode(context, audio, resume.fromMs).collect { pcm ->
                for (phrase in segmenter.feed(pcm)) emitPhrase(phrases, phrase, speakers)
            }
            for (phrase in segmenter.flush()) emitPhrase(phrases, phrase, speakers)
            for (gap in phrases.finish()) emit(TranscriptionUpdate.Segment(gap, processedMs = gap.endMs))
            val stats = phrases.stats
            DebugLog.i(TAG, "Finished: ${stats.phrases} phrases, ${stats.empty} empty, ${stats.errors} errors")
            emit(TranscriptionUpdate.Finished)
        } finally {
            recognizer.client.close()
        }
    }.flowOn(Dispatchers.Default)

    private suspend fun FlowCollector<TranscriptionUpdate>.emitPhrase(
        phrases: PhraseTranscriber,
        phrase: Phrase,
        speakers: SpeakerLabeling?,
    ) {
        for (segment in phrases.transcribe(phrase)) {
            emit(TranscriptionUpdate.Segment(segment, processedMs = phrase.endMs))
        }
        speakers?.let {
            for (voice in it.takeVoices()) emit(TranscriptionUpdate.Voice(voice))
            emit(TranscriptionUpdate.SpeakerState(it.tracker.snapshot()))
        }
        // Report progress for every phrase, including empty or failed ones, so problems are visible.
        emit(TranscriptionUpdate.Progress(processedMs = phrase.endMs, stats = phrases.stats))
    }

    /** The current ML Kit client, replaced when one is left broken by a busy model. */
    private inner class Recognizer(
        var client: SpeechRecognizer,
        val mode: Mode,
        val locale: Locale,
        val spaced: (String) -> String,
    ) : PhraseRecognizer {
        override suspend fun recognize(phrase: Phrase, padMs: Long): RecognitionResult =
            recognizeOnce(client, phrase, padMs, spaced)

        override suspend fun reset() {
            runCatching { client.close() }
            client = newClient(mode, locale)
            DebugLog.i(TAG, "Recreated ${mode.label} recognizer: ${statusName(client.checkStatus())}")
        }
    }

    private enum class Mode(val value: Int, val label: String) {
        ADVANCED(SpeechRecognizerOptions.Mode.MODE_ADVANCED, "Advanced (Gemini Nano)"),
        BASIC(SpeechRecognizerOptions.Mode.MODE_BASIC, "Basic"),
    }

    private fun newClient(mode: Mode, locale: Locale): SpeechRecognizer = SpeechRecognition.getClient(
        speechRecognizerOptions {
            this.locale = locale
            preferredMode = mode.value
        },
    )

    /** "ML Kit Basic", or with the locale when it isn't English: "ML Kit Basic (ja-JP)". */
    private fun label(mode: Mode, locale: Locale): String =
        "ML Kit ${mode.label}" + if (locale.language == Languages.ENGLISH) "" else " (${locale.toLanguageTag()})"

    /**
     * Prefers Gemini Nano, but falls back to Basic mode explicitly: on devices without Gemini Nano
     * an Advanced client reports UNAVAILABLE rather than switching modes by itself. With Gemini Nano
     * turned off in Settings, only Basic is tried.
     */
    private suspend fun openRecognizer(locale: Locale): Pair<SpeechRecognizer, Mode> {
        val statuses = mutableListOf<String>()
        val modes = if (useGeminiNano()) Mode.entries else listOf(Mode.BASIC)
        if (modes.size < Mode.entries.size) DebugLog.i(TAG, "Gemini Nano is turned off in Settings")
        for (mode in modes) {
            val recognizer = newClient(mode, locale)
            val status = runCatching { recognizer.checkStatus() }
                .onFailure { DebugLog.w(TAG, "checkStatus failed for ${mode.label}", it) }
                .getOrDefault(FeatureStatus.UNAVAILABLE)
            DebugLog.i(TAG, "${mode.label} (locale $locale) status: ${statusName(status)}")
            if (status != FeatureStatus.UNAVAILABLE) return recognizer to mode
            statuses += "${mode.label}: ${statusName(status)}"
            recognizer.close()
        }
        val details = statuses.joinToString("; ")
        throw TranscriptionException(
            TranscriptionError.RecognizerUnavailable(details),
            "On-device speech recognition isn't available on this device ($details)",
        )
    }

    /** Whether Gemini Nano's Advanced recognition can run here (available or downloadable), for the engine choice. */
    suspend fun advancedAvailable(language: String): Boolean {
        val locale = Languages.recognizerLocale(language)
        val client = newClient(Mode.ADVANCED, locale)
        return try {
            val status = runCatching { client.checkStatus() }.getOrDefault(FeatureStatus.UNAVAILABLE)
            DebugLog.i(TAG, "${Mode.ADVANCED.label} (locale $locale) status: ${statusName(status)}")
            status != FeatureStatus.UNAVAILABLE
        } finally {
            client.close()
        }
    }

    private fun statusName(status: Int) = when (status) {
        FeatureStatus.AVAILABLE -> "available"
        FeatureStatus.DOWNLOADABLE -> "downloadable"
        FeatureStatus.DOWNLOADING -> "downloading"
        FeatureStatus.UNAVAILABLE -> "unavailable"
        else -> "status $status"
    }

    private suspend fun FlowCollector<TranscriptionUpdate>.ensureModel(recognizer: SpeechRecognizer, mode: Mode) {
        when (val status = recognizer.checkStatus()) {
            FeatureStatus.AVAILABLE -> Unit

            FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> {
                DebugLog.i(TAG, "Downloading ${mode.label} model (${statusName(status)})")
                emit(TranscriptionUpdate.DownloadingModel)
                val failure = awaitModelDownload(TAG, recognizer.download(), { recognizer.checkStatus() })
                if (failure != null) {
                    throw TranscriptionException(
                        TranscriptionError.SpeechModelDownloadFailed(mode.label, failure),
                        "${mode.label} speech model download failed: $failure",
                    )
                }
            }

            else -> throw TranscriptionException(
                TranscriptionError.RecognizerLost(mode.label, statusName(status)),
                "${mode.label} speech recognition became unavailable (${statusName(status)})",
            )
        }
    }

    /**
     * Recognizes one phrase in ONE_SHOT mode. The phrase is written as a small WAV file because
     * files are the documented ONE_SHOT input (decoded by ML Kit itself). [spaced] puts spaces
     * between the words of languages written without them (Japanese, #61).
     */
    private suspend fun recognizeOnce(
        recognizer: SpeechRecognizer,
        phrase: Phrase,
        padMs: Long,
        spaced: (String) -> String,
    ): RecognitionResult {
        val pad = ShortArray((padMs * Resampler.TARGET_SAMPLE_RATE / 1000).toInt())
        val file = withContext(Dispatchers.IO) {
            File(context.cacheDir, "phrase.wav").apply { writeBytes(Wav.encode(pad + phrase.samples + pad)) }
        }
        val source = AudioSource.fromFile(file)
        val text = StringBuilder()
        var error: String? = null
        val responses = mutableListOf<String>()
        val progress = mutableListOf<RecognitionProgress>()
        var firstResponseAt = 0L
        var lastResponseAt = 0L
        var finalizedWords = 0
        var currentPartial = ""
        try {
            val finished = withTimeoutOrNull(PHRASE_TIMEOUT_MS) {
                recognizer.startRecognition(speechRecognizerRequest { audioSource = source })
                    .transformWhile { r ->
                        emit(r)
                        r !is SpeechRecognizerResponse.CompletedResponse &&
                            r !is SpeechRecognizerResponse.ErrorResponse
                    }
                    .collect { r ->
                        val now = System.currentTimeMillis()
                        if (firstResponseAt == 0L) firstResponseAt = now
                        lastResponseAt = now
                        responses += r.javaClass.simpleName
                        when (r) {
                            is SpeechRecognizerResponse.PartialTextResponse -> {
                                currentPartial = spaced(r.text)
                                val count = finalizedWords + WordTimingEstimator.tokenize(currentPartial).size
                                progress += RecognitionProgress(now - firstResponseAt, count)
                            }

                            is SpeechRecognizerResponse.FinalTextResponse -> {
                                val final = spaced(r.text)
                                text.append(final).append(' ')
                                currentPartial = ""
                                finalizedWords += WordTimingEstimator.tokenize(final).size
                                progress += RecognitionProgress(now - firstResponseAt, finalizedWords, final = true)
                            }

                            is SpeechRecognizerResponse.ErrorResponse -> error = r.toString()

                            else -> Unit
                        }
                    }
                true
            }
            if (finished == null) error = "Recognition timed out after ${PHRASE_TIMEOUT_MS / 1000} s"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "${e.javaClass.simpleName}: ${e.message}"
            DebugLog.w(TAG, "Recognition threw for phrase at ${phrase.startMs} ms", e)
        } finally {
            source.close()
        }
        val summary = responses.groupingBy { it }.eachCount().entries.joinToString { "${it.key}×${it.value}" }
        // NO_SPEECH_DETECTED sometimes arrives after words were already heard: keep them.
        val salvage = error?.contains("NO_SPEECH") == true && currentPartial.isNotBlank()
        if (salvage) text.append(currentPartial)
        return RecognitionResult(
            text = text.toString().trim(),
            error = if (salvage) null else error,
            salvaged = salvage,
            responses = summary.ifEmpty { "none" },
            progress = progress,
            processingMs = lastResponseAt - firstResponseAt,
            padMs = padMs,
        )
    }

    private companion object {
        const val TAG = "MlKitTranscriber"
        const val PHRASE_TIMEOUT_MS = 60_000L
    }
}
