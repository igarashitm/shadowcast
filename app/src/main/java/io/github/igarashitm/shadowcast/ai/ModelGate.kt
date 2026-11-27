package io.github.igarashitm.shadowcast.ai

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Serializes use of the on-device model. AICore runs one Gemini Nano request at a time: a lookup
 * started during transcription failed with BUSY, and a recognizer interrupted that way kept failing
 * with INVALID_REQUEST until recreated.
 *
 * Transcription takes the gate once per phrase and lookups once per request. The mutex is fair
 * (first come, first served), so a lookup waits at most for the phrase in progress.
 */
class ModelGate {
    @PublishedApi
    internal val mutex = Mutex()

    suspend inline fun <T> withModel(block: () -> T): T = mutex.withLock { block() }

    companion object {
        /** True when [error] means the model was busy (another request or app was using it). */
        fun isBusy(error: Throwable): Boolean = generateSequence(error) { it.cause }.any { e ->
            val message = e.message.orEmpty()
            message.contains("BUSY") || message.contains("ErrorCode 9")
        }
    }
}
