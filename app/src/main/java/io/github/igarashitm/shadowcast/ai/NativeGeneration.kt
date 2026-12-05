package io.github.igarashitm.shadowcast.ai

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What a native runtime reports while it generates, from its own thread. */
interface GenerationCallback {
    fun text(piece: String)

    fun done()

    fun failed(error: Throwable)
}

/**
 * Streams one native generation started by [start], and makes stopping it safe: [close] (freeing
 * the native conversation) only runs once the generation has finished.
 *
 * LiteRT-LM's own flow ignores cancellation, so a lookup cancelled mid-answer (a new lookup, a
 * language switch) went on generating natively while its conversation was deleted underneath it,
 * which crashed the app, or blocked the thread that deleted it. Now cancelling calls [cancel], waits
 * for the runtime to report the end (at most [cancelWaitMs], so a runtime that never reports can't
 * hang the next lookup), and only then calls [close].
 */
fun nativeGeneration(
    start: (GenerationCallback) -> Unit,
    cancel: () -> Unit,
    close: () -> Unit,
    cancelWaitMs: Long = CANCEL_WAIT_MS,
): Flow<String> = channelFlow {
    val finished = CompletableDeferred<Unit>()
    val callback = object : GenerationCallback {
        override fun text(piece: String) {
            trySend(piece)
        }

        override fun done() {
            finished.complete(Unit)
        }

        override fun failed(error: Throwable) {
            finished.completeExceptionally(error)
        }
    }
    var started = false
    try {
        start(callback)
        started = true
        finished.await()
    } finally {
        withContext(NonCancellable) {
            if (started && !finished.isCompleted) {
                runCatching { cancel() }
                withTimeoutOrNull(cancelWaitMs) { finished.join() }
            }
            close()
        }
    }
}.buffer(Channel.UNLIMITED)

private const val CANCEL_WAIT_MS = 10_000L
