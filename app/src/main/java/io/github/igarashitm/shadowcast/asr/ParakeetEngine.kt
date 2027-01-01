package io.github.igarashitm.shadowcast.asr

import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.transcript.TranscriptionError
import io.github.igarashitm.shadowcast.transcript.TranscriptionException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps one Parakeet recognizer loaded for the whole app (#40): loading takes seconds (9.4 s for
 * 0.6B on the TB336FU) and up to 1 GB of memory, so it is loaded once, shared by the player and
 * transcribing ahead, and released after [IDLE_MS] without use or when the app goes to the
 * background ([onBackground]). Phrases are recognized one at a time across all users, which also
 * keeps two transcriptions from doubling the load. [CrashGuard] marks the model while it is in
 * memory, so a process killed for memory is noticed at the next start.
 */
class ParakeetEngine(
    private val models: AsrModelStore,
    private val guard: CrashGuard,
    private val scope: CoroutineScope,
) {
    private val lock = Mutex()
    private var loaded: Pair<AsrModel, SherpaOfflineAsr>? = null
    private var users = 0
    private var idle: Job? = null

    /**
     * Called before Parakeet loads, with no lookup answering ([withoutModel] is done), so an
     * on-device lookup model kept for the next lookup (#43) can free its memory first.
     */
    @Volatile
    var beforeLoad: (suspend () -> Unit)? = null

    /**
     * Whether an on-device lookup model keeps the memory for the next lookup (#93): transcriptions
     * wait for it before they load Parakeet again. What the user waits for ([acquireSoon]) doesn't.
     */
    @Volatile
    var heldByLookup: () -> Boolean = { false }

    /** [takeTurn] once no lookup holds the memory. */
    private suspend fun takeTurnAfterLookups() {
        while (true) {
            while (heldByLookup()) delay(HOLD_POLL_MS)
            takeTurn()
            if (!heldByLookup()) return
            turn.release()
        }
    }

    /** Loads [model] if it isn't already, and keeps it while the caller transcribes; pair with [release]. */
    suspend fun acquire(model: AsrModel): TokenRecognizer {
        takeTurnAfterLookups()
        try {
            acquireLocked(model)
        } finally {
            turn.release()
        }
        return TokenRecognizer { samples ->
            takeTurnAfterLookups()
            recognize(model, samples)
        }
    }

    /**
     * [acquire] for something the user waits for ("As said here"): null when the engine isn't free
     * within [waitMs], because an on-device lookup model is answering, or when a transcription uses
     * another model, which this would unload. Loading may still take longer than [waitMs].
     */
    suspend fun acquireSoon(model: AsrModel, waitMs: Long): TokenRecognizer? {
        if (!takeTurn(waitMs)) return null
        try {
            if (lock.withLock { users > 0 && loaded != null && loaded?.first != model }) return null
            acquireLocked(model)
        } finally {
            turn.release()
        }
        return TokenRecognizer { samples ->
            takeTurn()
            recognize(model, samples)
        }
    }

    /**
     * Waits for the [turn], at most [waitMs] when given, and says whether it was taken. A caller
     * cancelled just as it got the turn gives it back; otherwise nobody could recognize again.
     */
    private suspend fun takeTurn(waitMs: Long? = null): Boolean {
        var taken = false
        try {
            runInterruptible(Dispatchers.IO) {
                if (waitMs == null) turn.acquire()
                taken = waitMs == null || turn.tryAcquire(waitMs, TimeUnit.MILLISECONDS)
            }
        } catch (e: CancellationException) {
            if (taken) turn.release()
            throw e
        }
        return taken
    }

    private suspend fun acquireLocked(model: AsrModel) {
        lock.withLock {
            idle?.cancel()
            if (loaded?.first != model) {
                unloadLocked()
                beforeLoad?.invoke()
                guard.loading(model)
                val started = System.currentTimeMillis()
                try {
                    loaded = model to SherpaOfflineAsr(model, models.modelDir(model))
                } catch (e: Exception) {
                    guard.released()
                    throw TranscriptionException(
                        TranscriptionError.ModelLoadFailed(model.name, e.message ?: e.javaClass.simpleName),
                        "Couldn't load ${model.name} (${e.message})",
                        e,
                    )
                }
                DebugLog.i(TAG, "Loaded ${model.name} in ${System.currentTimeMillis() - started} ms")
            }
            users++
        }
    }

    suspend fun release() {
        lock.withLock {
            users = (users - 1).coerceAtLeast(0)
            if (users == 0) {
                idle = scope.launch {
                    delay(IDLE_MS)
                    lock.withLock { if (users == 0) unloadLocked("idle for ${IDLE_MS / 60_000} minutes") }
                }
            }
        }
    }

    /**
     * Unloads the model now, so another large model fits in memory (the LLM lookup benchmark,
     * #43); false while a transcription uses it.
     */
    suspend fun unloadNow(why: String): Boolean = lock.withLock {
        if (users > 0) return@withLock false
        idle?.cancel()
        unloadLocked(why)
        true
    }

    /**
     * Runs [block] with Parakeet's memory free, for an on-device lookup model (#43): Parakeet (up to
     * 1 GB) and a small LLM (0.5–1.5 GB) don't both fit on a 4 GB device. The model is unloaded
     * even while a transcription uses it; that transcription's next phrase waits until [block] is
     * done and then loads the model again (seconds, once), so the lookup comes first and nothing
     * is lost.
     */
    suspend fun <T> withoutModel(why: String, block: suspend () -> T): T {
        takeTurn()
        try {
            lock.withLock { unloadLocked(why) }
            return block()
        } finally {
            turn.release()
        }
    }

    /** Frees the memory when the app's screens are gone, unless a transcription still runs. */
    fun onBackground() {
        scope.launch { lock.withLock { if (users == 0) unloadLocked("the app went to the background") } }
    }

    /**
     * One phrase at a time, across all transcriptions, and none while [withoutModel] has the
     * memory. A semaphore rather than a monitor, as [withoutModel] holds it across suspensions; fair,
     * so a transcription going from phrase to phrase lets a waiting lookup in between.
     */
    private val turn = Semaphore(1, true)

    /**
     * Recognizes one phrase with the [turn] taken, gives it back, and says how long recognizing alone
     * took. After [withoutModel] the model is gone while the transcription still holds it, so it is
     * loaded again first.
     */
    private suspend fun recognize(model: AsrModel, samples: ShortArray): RecognizedTokens {
        try {
            val asr = loaded?.takeIf { it.first == model }?.second
                ?: lock.withLock {
                    beforeLoad?.invoke()
                    reloadLocked(model)
                }
            val started = System.nanoTime()
            val tokens = asr.recognizeTokens(samples)
            return RecognizedTokens(
                tokens.text,
                tokens.tokens,
                tokens.timestampsSec,
                tokens.durationsSec,
                recognizedMs = (System.nanoTime() - started) / 1_000_000,
            )
        } finally {
            turn.release()
        }
    }

    private fun reloadLocked(model: AsrModel): SherpaOfflineAsr {
        loaded?.takeIf { it.first == model }?.let { return it.second }
        unloadLocked()
        guard.loading(model)
        val started = System.currentTimeMillis()
        val asr = SherpaOfflineAsr(model, models.modelDir(model))
        loaded = model to asr
        DebugLog.i(TAG, "Loaded ${model.name} again in ${System.currentTimeMillis() - started} ms")
        return asr
    }

    private fun unloadLocked(why: String? = null) {
        val (model, asr) = loaded ?: return
        asr.close()
        loaded = null
        guard.released()
        DebugLog.i(TAG, "Released ${model.name}" + (why?.let { " ($it)" } ?: ""))
    }

    private companion object {
        const val TAG = "Asr"
        const val IDLE_MS = 3 * 60_000L
        const val HOLD_POLL_MS = 200L
    }
}
