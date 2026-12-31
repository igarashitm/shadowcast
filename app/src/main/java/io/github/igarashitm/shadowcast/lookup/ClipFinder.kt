package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.asr.TimedToken
import io.github.igarashitm.shadowcast.debug.Logger
import io.github.igarashitm.shadowcast.language.LanguageFeatures
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What it takes to find a selection in the audio when its word times are only estimated: [words]
 * of the transcript around it, which of them are [selected], and which make up the [phrase] (or
 * phrases) at [fromMs]..[toMs] that hold it. [estimatedMs] is where the transcript puts it.
 */
data class ClipSearch(
    val words: List<String>,
    val selected: IntRange,
    val phrase: IntRange,
    val fromMs: Long,
    val toMs: Long,
    val estimatedMs: Long,
    val language: String,
)

/** Recognizes a stretch of the open episode with measured word times; Parakeet on a device, a fake in tests. */
fun interface RangeRecognizer {
    suspend fun hear(fromMs: Long, toMs: Long): Heard
}

sealed interface Heard {
    /** The words heard; getting the model took [loadMs] of the time, near 0 when it was loaded. */
    data class Words(val words: List<TimedToken>, val loadMs: Long) : Heard

    data class Failed(val reason: String) : Heard
}

/**
 * Finds the exact audio of a looked-up selection for "As said here", by recognizing just its
 * phrase again with the installed Parakeet model ([recognizer], null without one) and matching the
 * words ([SelectionMatch]). Answers, "not found" included, are remembered until [forget], for a
 * second tap; failures that may pass (a busy engine, the time limit) are tried again.
 */
class ClipFinder(
    private val scope: CoroutineScope,
    private val log: Logger,
    private val clock: () -> Long = System::currentTimeMillis,
    private val recognizer: () -> RangeRecognizer?,
) {
    private val remembered = mutableMapOf<ClipSearch, SelectionMatch.Result>()

    /** Forgets what was found, when another episode opens. */
    fun forget() = remembered.clear()

    /** The span to play for [search], padded, or null to play the fallback. Cancelling stops the search. */
    suspend fun find(search: ClipSearch): LongRange? {
        val result = remembered[search]?.also { log.i("As said here: remembered") } ?: look(search)
        return (result as? SelectionMatch.Result.Found)?.let { LookupAudio.padded(it.startMs, it.endMs) }
    }

    private suspend fun look(search: ClipSearch): SelectionMatch.Result? {
        val at = "estimated at ${search.estimatedMs} ms"
        val from = (search.fromMs - MARGIN_MS).coerceAtLeast(0)
        val to = search.toMs + MARGIN_MS
        val ear = if (LanguageFeatures.parakeet(search.language)) recognizer() else null
        val skipped = when {
            ear == null -> "no Parakeet model for ${search.language}"
            to - from > MAX_SEARCH_MS -> "the phrases are ${to - from} ms long"
            else -> null
        }
        if (ear == null || skipped != null) {
            log.i("As said here: not searched ($skipped), $at")
            return null
        }
        val started = clock()
        val heard = hear(ear, from, to)
        val result = (heard as? Heard.Words)?.let {
            SelectionMatch.find(search.words, search.selected, search.phrase, it.words)
        }
        val took = "in ${clock() - started} ms" +
            ((heard as? Heard.Words)?.let { " (model ${it.loadMs} ms, ${it.words.size} words)" } ?: "")
        when (result) {
            is SelectionMatch.Result.Found -> log.i(
                "As said here: found $took, $at, found at ${result.startMs} ms " +
                    "(%+d ms)".format(result.startMs - search.estimatedMs),
            )

            is SelectionMatch.Result.NotFound -> log.i("As said here: not found (${result.reason}) $took, $at")

            null -> log.w("As said here: not found (${(heard as? Heard.Failed)?.reason ?: "time limit"}) $took, $at")
        }
        if (result != null) remembered[search] = result
        return result
    }

    /**
     * What [ear] hears, or null after [TIME_LIMIT_MS]. It runs in [scope] rather than as a child,
     * because loading a model can't be interrupted: the caller goes on at once when the time is up
     * or it is cancelled, and a load that was under way still serves the next tap.
     */
    private suspend fun hear(ear: RangeRecognizer, from: Long, to: Long): Heard? {
        val hearing = scope.async {
            try {
                ear.hear(from, to)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Heard.Failed("recognition failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        return try {
            withTimeoutOrNull(TIME_LIMIT_MS) { hearing.await() }
        } finally {
            hearing.cancel()
        }
    }

    companion object {
        /** How long a tap may wait: about what loading the 0.6B model takes on a low-end tablet. */
        const val TIME_LIMIT_MS = 10_000L

        /** Audio recognized on each side of the phrase, as its words may run over its edges. */
        const val MARGIN_MS = 500L

        /** Longest stretch to recognize: two or three phrases. */
        const val MAX_SEARCH_MS = 45_000L
    }
}
