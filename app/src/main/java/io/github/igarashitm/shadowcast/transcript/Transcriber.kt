package io.github.igarashitm.shadowcast.transcript

import android.net.Uri

/**
 * Produces a timestamped transcript for a local audio file.
 *
 * Planned implementations:
 * - ML Kit GenAI Speech Recognition (Advanced mode on Gemini Nano devices, Basic mode elsewhere)
 * - A CPU fallback such as whisper.cpp, if Basic mode turns out not to be good enough
 *
 * The player and transcript UI depend only on this interface, so the engine can change
 * without touching them.
 */
interface Transcriber {
    suspend fun transcribe(audio: Uri): List<TranscriptWord>
}

/** Placeholder transcript so highlighting and tap-to-seek can be tested before ASR is wired up. */
object SampleTranscript {
    val words: List<TranscriptWord> = listOf(
        "Welcome" to 0L, "back" to 600L, "to" to 1000L, "the" to 1200L, "podcast." to 1450L,
        "Today" to 2200L, "we're" to 2650L, "breaking" to 3000L, "down" to 3500L, "how" to 3900L,
        "to" to 4200L, "wrap" to 4450L, "your" to 4800L, "head" to 5100L, "around" to 5450L,
        "connected" to 6000L, "speech." to 6650L,
    ).mapIndexed { i, (text, start) -> TranscriptWord(i, text, start) }
}
