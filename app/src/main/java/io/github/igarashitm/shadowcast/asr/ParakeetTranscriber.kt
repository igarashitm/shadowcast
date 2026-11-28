package io.github.igarashitm.shadowcast.asr

import android.content.Context
import android.net.Uri
import io.github.igarashitm.shadowcast.audio.AudioDecoder
import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.audio.PhraseSegmenter
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.debug.Logger
import io.github.igarashitm.shadowcast.speaker.SpeakerLabeling
import io.github.igarashitm.shadowcast.speaker.SpeakerTracker
import io.github.igarashitm.shadowcast.transcript.CommonWords
import io.github.igarashitm.shadowcast.transcript.NameCorrector
import io.github.igarashitm.shadowcast.transcript.ResumePoint
import io.github.igarashitm.shadowcast.transcript.SegmentFinisher
import io.github.igarashitm.shadowcast.transcript.Transcriber
import io.github.igarashitm.shadowcast.transcript.TranscriptionUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Transcribes with a Parakeet model through sherpa-onnx (#40), phrase by phrase like ML Kit: the
 * app's [PhraseSegmenter] cuts the audio at pauses, [ParakeetPhrases] recognizes each phrase, and
 * the same [SegmentFinisher] fixes names and labels speakers. Glue only; the logic is plain Kotlin.
 * [onMeasured] gets the session's real-time factor at the end, for [ModelAdvisor].
 */
class ParakeetTranscriber(
    private val context: Context,
    private val engine: ParakeetEngine,
    private val model: AsrModel,
    private val slowFactor: () -> Double = { 1.0 },
    private val onMeasured: (AsrModel, Double) -> Unit = { _, _ -> },
) : Transcriber {
    override fun transcribe(
        audio: Uri,
        resume: ResumePoint,
        names: List<String>,
        speakers: SpeakerLabeling?,
    ): Flow<TranscriptionUpdate> = flow {
        DebugLog.i(TAG, "Transcribe $audio from ${resume.fromMs} ms with ${model.name}")
        val recognizer = engine.acquire(model)
        try {
            val durationMs = AudioDecoder.durationMs(context, audio)
            emit(TranscriptionUpdate.Started(durationMs, engine = label(model)))
            val log = Logger.debugLog(TAG)
            val corrector = NameCorrector(names, CommonWords.load(context)).takeIf { !it.isEmpty }
            if (corrector != null) DebugLog.i(TAG, "Watching for ${names.size} names from the episode's metadata")
            val phrases = ParakeetPhrases(
                recognizer,
                resume,
                SegmentFinisher(corrector, speakers, log),
                log,
                slowFactor = slowFactor(),
            )
            val segmenter = PhraseSegmenter(startMs = resume.fromMs)
            AudioDecoder.decode(context, audio, resume.fromMs).collect { pcm ->
                for (phrase in segmenter.feed(pcm)) emitPhrase(phrases, phrase, speakers)
            }
            for (phrase in segmenter.flush()) emitPhrase(phrases, phrase, speakers)
            speakers?.tracker?.cleanup()?.takeIf { it.isNotEmpty() }?.let { merged ->
                DebugLog.i(TAG, "Speakers merged or renumbered: $merged")
                emit(
                    TranscriptionUpdate.SpeakerRelabel(
                        merged.entries.associate { (from, to) ->
                            SpeakerTracker.label(from) to SpeakerTracker.label(to)
                        },
                    ),
                )
            }
            val stats = phrases.stats
            val rtf = phrases.speed.overallFactor
            DebugLog.i(
                TAG,
                "Finished: ${stats.phrases} phrases, ${stats.empty} empty, ${stats.errors} errors, " +
                    "${phrases.estimatedPhrases} with estimated times" + (rtf?.let { ", RTF %.2f".format(it) } ?: ""),
            )
            if (rtf != null && stats.phrases >= MIN_PHRASES_TO_MEASURE) onMeasured(model, rtf)
            emit(TranscriptionUpdate.Finished)
        } finally {
            engine.release()
        }
    }.flowOn(Dispatchers.Default)

    private suspend fun FlowCollector<TranscriptionUpdate>.emitPhrase(
        phrases: ParakeetPhrases,
        phrase: Phrase,
        speakers: SpeakerLabeling?,
    ) {
        val result = phrases.transcribe(phrase)
        emit(TranscriptionUpdate.Segment(result.segment, processedMs = phrase.endMs))
        speakers?.let { emit(TranscriptionUpdate.SpeakerState(it.tracker.snapshot())) }
        if (result.slow) emit(TranscriptionUpdate.Slow(phrases.speed.recentFactor ?: 0.0))
        emit(TranscriptionUpdate.Progress(processedMs = phrase.endMs, stats = phrases.stats))
    }

    companion object {
        private const val TAG = "Transcription"
        private const val MIN_PHRASES_TO_MEASURE = 10

        /** The engine label saved with the transcript, e.g. "Parakeet 0.6B". */
        fun label(model: AsrModel) = if (model == AsrModels.PARAKEET_LARGE) "Parakeet 0.6B" else "Parakeet 110M"
    }
}
