package io.github.igarashitm.shadowcast.transcript

import android.net.Uri
import io.github.igarashitm.shadowcast.speaker.PhraseVoice
import io.github.igarashitm.shadowcast.speaker.SpeakerLabeling
import kotlinx.coroutines.flow.Flow

/**
 * Produces a timestamped transcript for a local audio file, progressively from the start,
 * so playback can begin while later parts are still being transcribed.
 *
 * The player and transcript UI depend only on this interface, so the engine can change
 * (e.g. an exact-timing streaming engine, or a CPU fallback like whisper.cpp) without touching them.
 * Failures are thrown from the flow.
 */
interface Transcriber {
    /** [names] are proper nouns from the episode's metadata, used to fix misrecognized names. */
    fun transcribe(
        audio: Uri,
        resume: ResumePoint = ResumePoint.START,
        names: List<String> = emptyList(),
        speakers: SpeakerLabeling? = null,
        /** The episode's language ([io.github.igarashitm.shadowcast.language.Languages]), e.g. "en" or "ja". */
        language: String = "en",
    ): Flow<TranscriptionUpdate>
}

/** Where to continue an interrupted transcription, so indices keep counting up. */
data class ResumePoint(val fromMs: Long, val nextSegmentIndex: Int, val nextWordIndex: Int) {
    companion object {
        val START = ResumePoint(0L, 0, 0)
    }
}

sealed interface TranscriptionUpdate {
    /** The on-device speech model is being downloaded (first run only). */
    data object DownloadingModel : TranscriptionUpdate

    /** Transcription started; [totalMs] is the audio length (0 if unknown), [engine] is shown to the user. */
    data class Started(val totalMs: Long, val engine: String = "") : TranscriptionUpdate

    /** A new phrase is ready. [processedMs] is how far into the audio transcription has reached. */
    data class Segment(val segment: TranscriptSegment, val processedMs: Long) : TranscriptionUpdate

    /** Sent after every phrase, even ones that produced no text. */
    data class Progress(val processedMs: Long, val stats: TranscriptionStats) : TranscriptionUpdate

    /** Speaker tracking state after a phrase, to save so a resumed transcription keeps its labels. */
    data class SpeakerState(val snapshot: String) : TranscriptionUpdate

    /** A phrase's voice (its time and embedding, if computed yet), to save for the final speaker pass (#41). */
    data class Voice(val voice: PhraseVoice) : TranscriptionUpdate

    /** Recognition is slower than the audio over the last phrases ([realTimeFactor] > ~0.8); offer a smaller model. */
    data class Slow(val realTimeFactor: Double) : TranscriptionUpdate

    data object Finished : TranscriptionUpdate
}

/** Running counts for this transcription session, shown to help diagnose recognition problems. */
data class TranscriptionStats(
    val phrases: Int = 0,
    val empty: Int = 0,
    val errors: Int = 0,
    val lastError: String? = null,
)
