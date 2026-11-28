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
import io.github.igarashitm.shadowcast.audio.LinearResampler
import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.audio.PhraseSegmenter
import io.github.igarashitm.shadowcast.audio.Wav
import io.github.igarashitm.shadowcast.audio.splitAtQuietest
import io.github.igarashitm.shadowcast.debug.DebugLog
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    private val locale: Locale = Locale.US,
) : Transcriber {

    override fun transcribe(audio: Uri, resume: ResumePoint): Flow<TranscriptionUpdate> = flow {
        DebugLog.i(TAG, "Transcribe $audio from ${resume.fromMs} ms (segment ${resume.nextSegmentIndex})")
        val (recognizer, mode) = openRecognizer()
        val session = Session(recognizer, mode)
        try {
            ensureModel(recognizer, mode)
            val durationMs = AudioDecoder.durationMs(context, audio)
            DebugLog.i(TAG, "Using ${mode.label}; audio duration $durationMs ms")
            emit(TranscriptionUpdate.Started(durationMs, engine = "ML Kit ${mode.label}"))

            val segmenter = PhraseSegmenter(startMs = resume.fromMs)
            val state = Counters(resume.nextSegmentIndex, resume.nextWordIndex)
            AudioDecoder.decode(context, audio, resume.fromMs).collect { pcm ->
                for (phrase in segmenter.feed(pcm)) emitPhrase(session, phrase, state)
            }
            for (phrase in segmenter.flush()) emitPhrase(session, phrase, state)
            DebugLog.i(TAG, "Finished: ${state.phrases} phrases, ${state.empty} empty, ${state.errors} errors")
            emit(TranscriptionUpdate.Finished)
        } finally {
            session.recognizer.close()
        }
    }.flowOn(Dispatchers.Default)

    /** The current recognizer, replaced when one is left broken by a busy model. */
    private inner class Session(var recognizer: SpeechRecognizer, val mode: Mode) {
        suspend fun reset() {
            runCatching { recognizer.close() }
            recognizer = client(mode)
            DebugLog.i(TAG, "Recreated ${mode.label} recognizer: ${statusName(recognizer.checkStatus())}")
        }
    }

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
        val onsets = OnsetCalibrator()
        var lastError: String? = null
    }

    private suspend fun FlowCollector<TranscriptionUpdate>.ensureModel(recognizer: SpeechRecognizer, mode: Mode) {
        when (val status = recognizer.checkStatus()) {
            FeatureStatus.AVAILABLE -> Unit

            FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> {
                DebugLog.i(TAG, "Downloading ${mode.label} model (${statusName(status)})")
                emit(TranscriptionUpdate.DownloadingModel)
                val failure = awaitModelDownload(TAG, recognizer.download(), { recognizer.checkStatus() })
                if (failure != null) throw IllegalStateException("${mode.label} speech model download failed: $failure")
            }

            else -> throw UnsupportedOperationException(
                "${mode.label} speech recognition became unavailable (${statusName(status)})",
            )
        }
    }

    private suspend fun FlowCollector<TranscriptionUpdate>.emitPhrase(
        session: Session,
        phrase: Phrase,
        counters: Counters,
    ) {
        for ((part, result) in recognizeSplittingSparse(session, phrase, counters, depth = 0, label = "")) {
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
     * Recognizes [phrase] and, when the text is too sparse for its voiced span, again in halves:
     * the Basic recognizer can silently drop most of a long phrase (see [SparseSplit]).
     */
    private suspend fun recognizeSplittingSparse(
        session: Session,
        phrase: Phrase,
        counters: Counters,
        depth: Int,
        label: String,
    ): List<Pair<Phrase, RecognitionResult>> {
        val whole = recognizeWithRetry(session, phrase, counters, label)
        val single = whole.singleOrNull()?.second ?: return whole
        if (!SparseSplit.shouldSplit(single.text, phrase.voicedStartMs, phrase.voicedEndMs, depth)) return whole
        val halves = phrase.splitAtQuietest() ?: return whole
        val parts = recognizeSplittingSparse(session, halves.first, counters, depth + 1, "$label (sparse 1/2)") +
            recognizeSplittingSparse(session, halves.second, counters, depth + 1, "$label (sparse 2/2)")
        val wholeWords = WordTimingEstimator.tokenize(single.text).size
        val partWords = parts.sumOf { WordTimingEstimator.tokenize(it.second.text).size }
        val useParts = SparseSplit.preferParts(single.text, parts.map { it.second.text })
        DebugLog.i(
            TAG,
            "  sparse split ${phrase.startMs}-${phrase.endMs} ms: whole $wholeWords words, halves $partWords words; " +
                "using ${if (useParts) "halves" else "whole"}",
        )
        return if (useParts) parts else whole
    }

    /**
     * The Basic recognizer sometimes reports NO_SPEECH_DETECTED for phrases that clearly contain speech.
     * Retry with silence around the audio (recognizers often need a moment of silence to start
     * listening), then as two padded halves.
     */
    private suspend fun recognizeWithRetry(
        session: Session,
        phrase: Phrase,
        counters: Counters,
        label: String,
    ): List<Pair<Phrase, RecognitionResult>> {
        val result = recognizeLogged(session, phrase, counters, label = label, padMs = 0)
        if (result.text.isNotEmpty()) return listOf(phrase to result)

        val padded = recognizeLogged(session, phrase, counters, label = "$label (retry, padded)", padMs = RETRY_PAD_MS)
        if (padded.text.isNotEmpty()) return listOf(phrase to padded)

        val halves = phrase.splitAtQuietest() ?: return listOf(phrase to padded)
        return listOf(
            halves.first to recognizeLogged(session, halves.first, counters, "$label (retry 1/2)", RETRY_PAD_MS),
            halves.second to recognizeLogged(session, halves.second, counters, "$label (retry 2/2)", RETRY_PAD_MS),
        )
    }

    private suspend fun recognizeLogged(
        session: Session,
        phrase: Phrase,
        counters: Counters,
        label: String,
        padMs: Long,
    ): RecognitionResult {
        val started = System.currentTimeMillis()
        var result = gate.withModel { recognize(session, phrase, padMs) }
        // A busy model (e.g. a lookup running) is temporary: wait, recreate the recognizer, try again.
        var attempt = 0
        while (result.transient && attempt < MAX_TRANSIENT_RETRIES) {
            attempt++
            DebugLog.w(TAG, "Model busy (${result.error}); retry $attempt in ${attempt}s with a new recognizer")
            delay(1_000L * attempt)
            session.reset()
            result = gate.withModel { recognize(session, phrase, padMs) }
        }
        val elapsed = System.currentTimeMillis() - started
        counters.phrases++
        DebugLog.i(
            TAG,
            "Phrase #${counters.phrases}$label ${phrase.startMs}-${phrase.endMs} ms " +
                "(voiced ${phrase.voicedStartMs}-${phrase.voicedEndMs}), " +
                "recognized in $elapsed ms for ${phrase.endMs - phrase.startMs} ms audio: " +
                (result.error?.let { "ERROR $it" } ?: "\"${result.text.take(80)}\"") +
                (if (result.salvaged) " (kept partial text after NO_SPEECH)" else "") +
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
        // Words are spread over the voiced span; partial results that show music before a word move it later.
        val timed = estimateWords(phrase, result, counters)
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

    private fun estimateWords(
        phrase: Phrase,
        result: RecognitionResult,
        counters: Counters,
    ): List<Pair<String, Long>> {
        val audioStartMs = phrase.startMs - result.padMs
        val audioEndMs = phrase.endMs + result.padMs
        val lagMs = counters.onsets.lagMs
        val checkpoints = WordTimingEstimator.checkpoints(
            result.progress,
            result.processingMs,
            audioStartMs,
            audioEndMs,
            lagMs,
        )
        val estimate = WordTimingEstimator.estimate(
            result.text,
            phrase.startMs,
            phrase.voicedStartMs,
            phrase.voicedEndMs,
            checkpoints,
        )
        for (anchor in estimate.anchors) {
            DebugLog.i(
                TAG,
                "  gap before word ${anchor.wordIndex} \"${estimate.words[anchor.wordIndex].first}\": " +
                    "anchored at ${anchor.ms} ms, spread had it at ${anchor.spreadMs} ms (recognizer lag ~$lagMs ms)",
            )
        }
        if (WordTimingEstimator.isSparse(result.text, phrase.voicedStartMs, phrase.voicedEndMs)) {
            DebugLog.i(
                TAG,
                "  sparse: ${estimate.words.size} words in ${phrase.voicedEndMs - phrase.voicedStartMs} ms voiced, " +
                    "placed ${estimate.words.first().second}-${estimate.words.last().second} ms" +
                    if (checkpoints.isEmpty()) " (no partials)" else "",
            )
        } else {
            WordTimingEstimator.firstWordFromProgress(result.progress, result.processingMs, audioStartMs, audioEndMs)
                ?.let { counters.onsets.learn(it.coerceIn(phrase.startMs, phrase.endMs), phrase.voicedStartMs) }
        }
        return estimate.words
    }

    private class RecognitionResult(
        val text: String,
        val error: String?,
        val responses: String,
        /** When words appeared, for [WordTimingEstimator.firstWordFromProgress]. */
        val progress: List<RecognitionProgress>,
        val processingMs: Long,
        /** Silence sent before and after the phrase; [progress] spans it too. */
        val padMs: Long,
        /** True when the text came from partial results the recognizer discarded with NO_SPEECH_DETECTED. */
        val salvaged: Boolean = false,
    ) {
        val noSpeech: Boolean get() = error?.contains("NO_SPEECH") == true

        /** The model was busy or the recognizer broken by that; retrying with a new one helps. */
        val transient: Boolean get() = error?.let { it.contains("BUSY") || it.contains("INVALID_REQUEST") } == true
    }

    /**
     * Recognizes one phrase in ONE_SHOT mode. The phrase is written as a small WAV file because
     * files are the documented ONE_SHOT input (decoded by ML Kit itself).
     */
    private suspend fun recognize(session: Session, phrase: Phrase, padMs: Long): RecognitionResult {
        val pad = ShortArray((padMs * LinearResampler.TARGET_SAMPLE_RATE / 1000).toInt())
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
                session.recognizer.startRecognition(speechRecognizerRequest { audioSource = source })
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
                                currentPartial = r.text
                                val count = finalizedWords + WordTimingEstimator.tokenize(r.text).size
                                progress += RecognitionProgress(now - firstResponseAt, count)
                            }

                            is SpeechRecognizerResponse.FinalTextResponse -> {
                                text.append(r.text).append(' ')
                                currentPartial = ""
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
        const val MAX_CONSECUTIVE_ERRORS = 3
        const val RETRY_PAD_MS = 400L
        const val MAX_TRANSIENT_RETRIES = 5
    }
}
