package io.github.igarashitm.shadowcast.asr

import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.transcript.TranscriptionError
import io.github.igarashitm.shadowcast.transcript.TranscriptionException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

    /** Loads [model] if it isn't already, and keeps it while the caller transcribes; pair with [release]. */
    suspend fun acquire(model: AsrModel): TokenRecognizer {
        lock.withLock {
            idle?.cancel()
            users++
            if (loaded?.first != model) {
                unloadLocked()
                guard.loading(model)
                val started = System.currentTimeMillis()
                try {
                    loaded = model to SherpaOfflineAsr(model, models.modelDir(model))
                } catch (e: Exception) {
                    users--
                    guard.released()
                    throw TranscriptionException(
                        TranscriptionError.ModelLoadFailed(model.name, e.message ?: e.javaClass.simpleName),
                        "Couldn't load ${model.name} (${e.message})",
                        e,
                    )
                }
                DebugLog.i(TAG, "Loaded ${model.name} in ${System.currentTimeMillis() - started} ms")
            }
        }
        return TokenRecognizer { samples -> recognize(model, samples) }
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

    /** Frees the memory when the app's screens are gone, unless a transcription still runs. */
    fun onBackground() {
        scope.launch { lock.withLock { if (users == 0) unloadLocked("the app went to the background") } }
    }

    private val recognizing = Any()

    private fun recognize(model: AsrModel, samples: ShortArray): RecognizedTokens {
        val asr = loaded?.takeIf { it.first == model }?.second
            ?: throw IllegalStateException("${model.name} isn't loaded")
        return synchronized(recognizing) { asr.recognizeTokens(samples) }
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
    }
}
