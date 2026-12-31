package io.github.igarashitm.shadowcast.transcript

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * Keeps the app's own transcriptions out of a benchmark's way (#92): both use the same processor,
 * memory and Gemini Nano, so an episode transcribed meanwhile made the benchmark's times and even
 * its texts unreliable.
 *
 * [whilePaused] asks for the pause and waits until nothing transcribes any more. Whoever runs
 * transcriptions follows [paused]: it stops them when that turns true and continues them, from the
 * last saved phrase, when it turns false. One started during a pause waits by itself ([gated]).
 */
class TranscriptionPause {
    private val holds = MutableStateFlow(0)
    private val running = MutableStateFlow(0)

    /** Whether transcriptions should be stopped now. */
    val paused: Flow<Boolean> = holds.map { it > 0 }.distinctUntilChanged()

    /** Runs [block] with no transcription running; they may go on when it returns, fails or is cancelled. */
    suspend fun <T> whilePaused(block: suspend () -> T): T {
        holds.update { it + 1 }
        try {
            running.first { it == 0 }
            return block()
        } finally {
            holds.update { it - 1 }
        }
    }

    /** [transcription], started only once nothing pauses it, and counted as running until it ends. */
    fun <T> gated(transcription: Flow<T>): Flow<T> = flow {
        enter()
        try {
            emitAll(transcription)
        } finally {
            running.update { it - 1 }
        }
    }

    /**
     * Counts itself before looking for a pause, and [whilePaused] the other way round, so one of
     * them always sees the other.
     */
    private suspend fun enter() {
        while (true) {
            running.update { it + 1 }
            if (holds.value == 0) return
            running.update { it - 1 }
            holds.first { it == 0 }
        }
    }
}
