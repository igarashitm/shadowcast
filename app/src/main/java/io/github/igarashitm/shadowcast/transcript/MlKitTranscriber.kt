package io.github.igarashitm.shadowcast.transcript

import android.content.Context
import android.net.Uri
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizer
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import io.github.igarashitm.shadowcast.audio.AudioDecoder
import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.audio.PhraseSegmenter
import io.github.igarashitm.shadowcast.audio.Wav
import io.github.igarashitm.shadowcast.audio.splitAtQuietest
import io.github.igarashitm.shadowcast.debug.DebugLog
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
class MlKitTranscriber(private val context: Context, private val locale: Locale = Locale.US) : Transcriber {

    override fun transcribe(audio: Uri, resume: ResumePoint): Flow<TranscriptionUpdate> = flow {
        DebugLog.i(TAG, "Transcribe $audio from ${resume.fromMs} ms (segment ${resume.nextSegmentIndex})")
        val (recognizer, mode) = openRecognizer()
        try {
            ensureModel(recognizer, mode)
            val durationMs = AudioDecoder.durationMs(context, audio)
            DebugLog.i(TAG, "Using ${mode.label}; audio duration $durationMs ms")
            emit(TranscriptionUpdate.Started(durationMs, engine = "ML Kit ${mode.label}"))

            val segmenter = PhraseSegmenter(startMs = resume.fromMs)
            val state = Counters(resume.nextSegmentIndex, resume.nextWordIndex)
            AudioDecoder.decode(context, audio, resume.fromMs).collect { pcm ->
                for (phrase in segmenter.feed(pcm)) emitPhrase(recognizer, phrase, state)
            }
            for (phrase in segmenter.flush()) emitPhrase(recognizer, phrase, state)
            DebugLog.i(TAG, "Finished: ${state.phrases} phrases, ${state.empty} empty, ${state.errors} errors")
            emit(TranscriptionUpdate.Finished)
        } finally {
            recognizer.close()
        }
    }.flowOn(Dispatchers.Default)

    private enum class Mode(val value: Int, val label: String) {
        ADVANCED(SpeechRecognizerOptions.Mode.MODE_ADVANCED, "Advanced (Gemini Nano)"),
        BASIC(SpeechRecognizerOptions.Mode.MODE_BASIC, "Basic"),
    }

    private fun client(mode: Mode): SpeechRecognizer = SpeechRecognition.getClient(
        speechRecognizerOptions {
            locale = this@MlKitTranscriber.locale
            preferredMode = mode.value
        },
    )

    /**
     * Prefers Gemini Nano, but falls back to Basic mode explicitly: on devices without Gemini Nano
     * an Advanced client reports UNAVAILABLE rather than switching modes by itself.
     */
    private suspend fun openRecognizer(): Pair<SpeechRecognizer, Mode> {
        val statuses = mutableListOf<String>()
        for (mode in Mode.entries) {
            val recognizer = client(mode)
            val status = runCatching { recognizer.checkStatus() }
                .onFailure { DebugLog.w(TAG, "checkStatus failed for ${mode.label}", it) }
                .getOrDefault(FeatureStatus.UNAVAILABLE)
            DebugLog.i(TAG, "${mode.label} (locale $locale) status: ${statusName(status)}")
            if (status != FeatureStatus.UNAVAILABLE) return recognizer to mode
            statuses += "${mode.label}: ${statusName(status)}"
            recognizer.close()
        }
        throw UnsupportedOperationException(
            "On-device speech recognition isn't available on this device (${statuses.joinToString("; ")}). " +
                "Make sure Android System Intelligence / AICore and Google Play services are up to date.",
        )
    }

    private fun statusName(status: Int) = when (status) {
        FeatureStatus.AVAILABLE -> "available"
        FeatureStatus.DOWNLOADABLE -> "downloadable"
        FeatureStatus.DOWNLOADING -> "downloading"
        FeatureStatus.UNAVAILABLE -> "unavailable"
        else -> "status $status"
    }

    private class Counters(var segments: Int, var words: Int) {
        var phrases = 0
        var empty = 0
        var errors = 0
        var consecutiveErrors = 0
        var lastError: String? = null
    }

    private suspend fun FlowCollector<TranscriptionUpdate>.ensureModel(recognizer: SpeechRecognizer, mode: Mode) {
        when (val status = recognizer.checkStatus()) {
            FeatureStatus.AVAILABLE -> Unit

            FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> {
                DebugLog.i(TAG, "Downloading ${mode.label} model (${statusName(status)})")
                emit(TranscriptionUpdate.DownloadingModel)
                recognizer.download()
                    .transformWhile { s ->
                        if (s !is DownloadStatus.DownloadProgress) DebugLog.i(TAG, "Download: $s")
                        emit(s)
                        s !is DownloadStatus.DownloadCompleted && s !is DownloadStatus.DownloadFailed
                    }
                    .collect { s ->
                        if (s is DownloadStatus.DownloadFailed) {
                            throw IllegalStateException("${mode.label} speech model download failed: $s")
                        }
                    }
            }

            else -> throw UnsupportedOperationException(
                "${mode.label} speech recognition became unavailable (${statusName(status)})",
            )
        }
    }

    private suspend fun FlowCollector<TranscriptionUpdate>.emitPhrase(
        recognizer: SpeechRecognizer,
        phrase: Phrase,
        counters: Counters,
    ) {
        for ((part, result) in recognizeWithRetry(recognizer, phrase, counters)) {
            emitSegment(part, result, counters)
        }
        // Report progress for every phrase, including empty or failed ones, so problems are visible.
        emit(
            TranscriptionUpdate.Progress(
                processedMs = phrase.endMs,
                stats = TranscriptionStats(counters.phrases, counters.empty, counters.errors, counters.lastError),
            ),
        )
    }

    /**
     * The Basic recognizer sometimes reports NO_SPEECH_DETECTED for phrases that clearly contain speech.
     * Retrying the two halves separately usually recovers most of it.
     */
    private suspend fun recognizeWithRetry(
        recognizer: SpeechRecognizer,
        phrase: Phrase,
        counters: Counters,
    ): List<Pair<Phrase, RecognitionResult>> {
        val result = recognizeLogged(recognizer, phrase, counters, label = "")
        if (result.text.isNotEmpty()) return listOf(phrase to result)
        val halves = phrase.splitAtQuietest() ?: return listOf(phrase to result)
        DebugLog.i(TAG, "Retrying ${phrase.startMs}-${phrase.endMs} ms as two halves")
        return listOf(
            halves.first to recognizeLogged(recognizer, halves.first, counters, label = " (retry 1/2)"),
            halves.second to recognizeLogged(recognizer, halves.second, counters, label = " (retry 2/2)"),
        )
    }

    private suspend fun recognizeLogged(
        recognizer: SpeechRecognizer,
        phrase: Phrase,
        counters: Counters,
        label: String,
    ): RecognitionResult {
        val started = System.currentTimeMillis()
        val result = recognize(recognizer, phrase)
        val elapsed = System.currentTimeMillis() - started
        counters.phrases++
        DebugLog.i(
            TAG,
            "Phrase #${counters.phrases}$label ${phrase.startMs}-${phrase.endMs} ms " +
                "(voiced ${phrase.voicedStartMs}-${phrase.voicedEndMs}), " +
                "recognized in $elapsed ms for ${phrase.endMs - phrase.startMs} ms audio: " +
                (result.error?.let { "ERROR $it" } ?: "\"${result.text.take(80)}\"") +
                " [responses: ${result.responses}]",
        )
        when {
            result.error == null -> counters.consecutiveErrors = 0

            result.noSpeech -> counters.lastError = result.error

            else -> {
                counters.errors++
                counters.consecutiveErrors++
                counters.lastError = result.error
                if (counters.consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
                    // Something systematic (permission, engine failure): stop instead of running through
                    // the whole episode and saving an empty transcript as "complete".
                    throw IllegalStateException("Speech recognition keeps failing: ${result.error}")
                }
            }
        }
        return result
    }

    private suspend fun FlowCollector<TranscriptionUpdate>.emitSegment(
        phrase: Phrase,
        result: RecognitionResult,
        counters: Counters,
    ) {
        val fromProgress = WordTimingEstimator.estimateFromProgress(
            text = result.text,
            progress = result.progress,
            processingMs = result.processingMs,
            phraseStartMs = phrase.startMs,
            phraseEndMs = phrase.endMs,
            voicedStartMs = phrase.voicedStartMs,
            voicedEndMs = phrase.voicedEndMs,
        )
        val byLength = WordTimingEstimator.estimate(
            result.text,
            phrase.startMs,
            phrase.voicedStartMs,
            phrase.voicedEndMs,
        )
        if (fromProgress != null && byLength.isNotEmpty()) {
            DebugLog.i(
                TAG,
                "  timing from ${result.progress.size} partials; first word at ${fromProgress.first().second} ms " +
                    "(length-based ${byLength.first().second} ms)",
            )
        }
        val timed = fromProgress ?: byLength

        val segmentIndex = counters.segments++
        if (timed.isEmpty()) {
            // Keep a visible gap so playback highlighting doesn't stick to the previous phrase.
            counters.empty++
            emit(
                TranscriptionUpdate.Segment(
                    TranscriptSegment(segmentIndex, phrase.startMs, phrase.endMs, emptyList()),
                    processedMs = phrase.endMs,
                ),
            )
            return
        }
        val words = timed.map { (word, startMs) ->
            TranscriptWord(index = counters.words++, text = word, startMs = startMs, segmentIndex = segmentIndex)
        }
        emit(
            TranscriptionUpdate.Segment(
                TranscriptSegment(segmentIndex, words.first().startMs, phrase.endMs, words),
                processedMs = phrase.endMs,
            ),
        )
    }

    private class RecognitionResult(
        val text: String,
        val error: String?,
        val responses: String,
        /** When words appeared, for [WordTimingEstimator.estimateFromProgress]. */
        val progress: List<RecognitionProgress>,
        val processingMs: Long,
    ) {
        val noSpeech: Boolean get() = error?.contains("NO_SPEECH") == true
    }

    /**
     * Recognizes one phrase in ONE_SHOT mode. The phrase is written as a small WAV file because
     * files are the documented ONE_SHOT input (decoded by ML Kit itself).
     */
    private suspend fun recognize(recognizer: SpeechRecognizer, phrase: Phrase): RecognitionResult {
        val file = withContext(Dispatchers.IO) {
            File(context.cacheDir, "phrase.wav").apply { writeBytes(Wav.encode(phrase.samples)) }
        }
        val source = AudioSource.fromFile(file)
        val text = StringBuilder()
        var error: String? = null
        val responses = mutableListOf<String>()
        val progress = mutableListOf<RecognitionProgress>()
        var firstResponseAt = 0L
        var lastResponseAt = 0L
        var finalizedWords = 0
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
                                val count = finalizedWords + WordTimingEstimator.tokenize(r.text).size
                                progress += RecognitionProgress(now - firstResponseAt, count)
                            }

                            is SpeechRecognizerResponse.FinalTextResponse -> {
                                text.append(r.text).append(' ')
                                finalizedWords += WordTimingEstimator.tokenize(r.text).size
                                progress += RecognitionProgress(now - firstResponseAt, finalizedWords)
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
        return RecognitionResult(
            text = text.toString().trim(),
            error = error,
            responses = summary.ifEmpty { "none" },
            progress = progress,
            processingMs = lastResponseAt - firstResponseAt,
        )
    }

    private companion object {
        const val TAG = "MlKitTranscriber"
        const val PHRASE_TIMEOUT_MS = 60_000L
        const val MAX_CONSECUTIVE_ERRORS = 3
    }
}
