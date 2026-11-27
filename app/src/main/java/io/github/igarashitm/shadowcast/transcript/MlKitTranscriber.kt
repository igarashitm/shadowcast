package io.github.igarashitm.shadowcast.transcript

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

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
    private val locale: Locale = Locale.US,
) : Transcriber {

    override fun transcribe(audio: Uri, resume: ResumePoint): Flow<TranscriptionUpdate> = flow {
        val (recognizer, mode) = openRecognizer()
        try {
            ensureModel(recognizer, mode)
            emit(TranscriptionUpdate.Started(AudioDecoder.durationMs(context, audio), engine = "ML Kit ${mode.label}"))

            val segmenter = PhraseSegmenter(startMs = resume.fromMs)
            val state = Counters(resume.nextSegmentIndex, resume.nextWordIndex)
            AudioDecoder.decode(context, audio, resume.fromMs).collect { pcm ->
                for (phrase in segmenter.feed(pcm)) emitPhrase(recognizer, phrase, state)
            }
            for (phrase in segmenter.flush()) emitPhrase(recognizer, phrase, state)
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
        }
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
                .onFailure { Log.w(TAG, "checkStatus failed for $mode", it) }
                .getOrDefault(FeatureStatus.UNAVAILABLE)
            Log.i(TAG, "Speech recognition $mode status: ${statusName(status)}")
            if (status != FeatureStatus.UNAVAILABLE) return recognizer to mode
            statuses += "${mode.label}: ${statusName(status)}"
            recognizer.close()
        }
        throw UnsupportedOperationException(
            "On-device speech recognition isn't available on this device (${statuses.joinToString("; ")}). " +
                "Make sure Android System Intelligence / AICore and Google Play services are up to date."
        )
    }

    private fun statusName(status: Int) = when (status) {
        FeatureStatus.AVAILABLE -> "available"
        FeatureStatus.DOWNLOADABLE -> "downloadable"
        FeatureStatus.DOWNLOADING -> "downloading"
        FeatureStatus.UNAVAILABLE -> "unavailable"
        else -> "status $status"
    }

    private class Counters(var segments: Int, var words: Int)

    private suspend fun FlowCollector<TranscriptionUpdate>.ensureModel(recognizer: SpeechRecognizer, mode: Mode) {
        when (val status = recognizer.checkStatus()) {
            FeatureStatus.AVAILABLE -> Unit
            FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> {
                emit(TranscriptionUpdate.DownloadingModel)
                recognizer.download()
                    .transformWhile { s ->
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
                "${mode.label} speech recognition became unavailable (${statusName(status)})"
            )
        }
    }

    private suspend fun FlowCollector<TranscriptionUpdate>.emitPhrase(
        recognizer: SpeechRecognizer,
        phrase: Phrase,
        counters: Counters,
    ) {
        val text = recognize(recognizer, phrase)
        val timed = WordTimingEstimator.estimate(text, phrase.startMs, phrase.voicedStartMs, phrase.voicedEndMs)
        if (timed.isEmpty()) return

        val segmentIndex = counters.segments++
        val words = timed.map { (word, startMs) ->
            TranscriptWord(index = counters.words++, text = word, startMs = startMs, segmentIndex = segmentIndex)
        }
        emit(
            TranscriptionUpdate.Segment(
                TranscriptSegment(segmentIndex, words.first().startMs, phrase.endMs, words),
                processedMs = phrase.endMs,
            )
        )
    }

    /** Recognizes one phrase of raw 16 kHz mono PCM in ONE_SHOT mode and returns its text. */
    private suspend fun recognize(recognizer: SpeechRecognizer, phrase: Phrase): String = coroutineScope {
        val (readFd, writeFd) = ParcelFileDescriptor.createPipe()
        val source = AudioSource.fromPfd(readFd, AudioSource.Mode.ONE_SHOT)

        // ONE_SHOT input may be written as fast as possible; closing the write end marks end of audio.
        val writer = launch(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(writeFd).use { it.write(phrase.samples.toLittleEndianBytes()) }
            }
        }

        try {
            val text = StringBuilder()
            recognizer.startRecognition(speechRecognizerRequest { audioSource = source })
                .transformWhile { r ->
                    emit(r)
                    r !is SpeechRecognizerResponse.CompletedResponse && r !is SpeechRecognizerResponse.ErrorResponse
                }
                .collect { r ->
                    when (r) {
                        is SpeechRecognizerResponse.FinalTextResponse -> text.append(r.text).append(' ')
                        is SpeechRecognizerResponse.ErrorResponse ->
                            Log.w(TAG, "Recognition failed for phrase at ${phrase.startMs} ms: $r")
                        else -> Unit
                    }
                }
            text.toString().trim()
        } finally {
            writer.cancel()
            source.close()
        }
    }

    private fun ShortArray.toLittleEndianBytes(): ByteArray {
        val bytes = ByteBuffer.allocate(size * 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.asShortBuffer().put(this)
        return bytes.array()
    }

    private companion object {
        const val TAG = "MlKitTranscriber"
    }
}
