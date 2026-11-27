package io.github.igarashitm.shadowcast.transcript

/** A partial recognition result: when it arrived and how many words had been recognized so far. */
data class RecognitionProgress(
    /** Milliseconds since the recognizer's first response for this phrase. */
    val atMs: Long,
    /** Total words recognized so far in this phrase (finalized plus current partial). */
    val wordCount: Int,
)

/**
 * Estimates per-word start times inside a phrase, since ML Kit gives no timestamps in ONE_SHOT mode.
 *
 * Two strategies:
 * - [estimateFromProgress]: the recognizer works through a phrase's audio at a steady pace (much
 *   faster than real time), streaming partial results as it goes. The moment a word first shows up
 *   tells roughly how far into the audio it is. This handles music or noise at the start of a phrase,
 *   which the energy-based voice detector counts as speech.
 * - [estimate]: shares the voiced span out by word length. Used when there are too few partials.
 *
 * Errors stay inside the phrase: every phrase starts at its measured time.
 */
object WordTimingEstimator {
    /** Energy gating misses the soft onset of the first word; start a little earlier. */
    private const val ONSET_PAD_MS = 80L
    private const val PER_WORD_WEIGHT = 2

    /** A word appears in partial results a little after it is spoken. Audio time, in ms. */
    private const val RECOGNIZER_LAG_MS = 200L

    /** Fewer partials than this carry too little timing information. */
    private const val MIN_PROGRESS_POINTS = 3

    /** Marks a word whose time isn't known yet (times themselves can be negative before clamping). */
    private const val UNKNOWN = Long.MIN_VALUE

    fun tokenize(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotBlank() }

    fun estimate(text: String, phraseStartMs: Long, voicedStartMs: Long, voicedEndMs: Long): List<Pair<String, Long>> {
        val tokens = tokenize(text)
        if (tokens.isEmpty()) return emptyList()
        val first = (voicedStartMs - ONSET_PAD_MS).coerceAtLeast(phraseStartMs)
        val times = shareByLength(tokens, voicedStartMs, voicedEndMs)
        times[0] = first
        return tokens.zip(times.toList())
    }

    /**
     * Estimates word times from when words first appeared in partial results.
     * Returns null when [progress] doesn't carry enough information; use [estimate] then.
     *
     * [processingMs] is the time from the first to the last response; it spans the phrase's whole
     * audio, [phraseStartMs]..[phraseEndMs].
     */
    fun estimateFromProgress(
        text: String,
        progress: List<RecognitionProgress>,
        processingMs: Long,
        phraseStartMs: Long,
        phraseEndMs: Long,
        voicedStartMs: Long,
        voicedEndMs: Long,
    ): List<Pair<String, Long>>? {
        val tokens = tokenize(text)
        if (tokens.isEmpty() || processingMs <= 0 || progress.size < MIN_PROGRESS_POINTS) return null

        // Partials can be revised to fewer words; only count growth.
        var maxCount = 0
        val growth = progress.sortedBy { it.atMs }.map { p ->
            maxCount = maxOf(maxCount, p.wordCount)
            p.atMs to maxCount
        }

        val audioSpan = (phraseEndMs - phraseStartMs).toDouble()
        val times = LongArray(tokens.size) { UNKNOWN }
        var p = 0
        for (k in tokens.indices) {
            while (p < growth.size && growth[p].second <= k) p++
            if (p == growth.size) break
            val fraction = growth[p].first.toDouble() / processingMs
            times[k] = phraseStartMs + (audioSpan * fraction).toLong() - RECOGNIZER_LAG_MS
        }
        if (times[0] == UNKNOWN) return null

        // Words that only appeared in the final result: share the rest of the speech by length.
        val lastKnown = times.indexOfLast { it != UNKNOWN }
        if (lastKnown < tokens.lastIndex) {
            val from = times[lastKnown].coerceAtMost(voicedEndMs)
            val tail = shareByLength(tokens.subList(lastKnown, tokens.size), from, voicedEndMs.coerceAtLeast(from))
            for (i in 1 until tail.size) times[lastKnown + i] = tail[i]
        }

        // Keep times ordered and inside the phrase's speech.
        val earliest = (voicedStartMs - ONSET_PAD_MS).coerceAtLeast(phraseStartMs)
        for (k in tokens.indices) {
            var t = times[k].coerceIn(earliest, voicedEndMs.coerceAtLeast(earliest))
            if (k > 0) t = maxOf(t, times[k - 1])
            times[k] = t
        }
        return tokens.zip(times.toList())
    }

    /** Start times for [tokens] spread over [startMs]..[endMs] in proportion to word length. */
    private fun shareByLength(tokens: List<String>, startMs: Long, endMs: Long): LongArray {
        val weights = tokens.map { token -> token.count { it.isLetterOrDigit() } + PER_WORD_WEIGHT }
        val total = weights.sum().toDouble()
        val span = (endMs - startMs).coerceAtLeast(1)
        var cumulative = 0
        return LongArray(tokens.size) { i ->
            val start = startMs + (span * (cumulative / total)).toLong()
            cumulative += weights[i]
            start
        }
    }
}
