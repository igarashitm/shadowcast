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
 * Words are spread over the phrase's voiced span by length ([estimate]). The voiced span comes from
 * the energy-based detector, which is accurate for speech but counts music as speech too; when
 * partial results show the words starting well after that (see [OnsetCalibrator]), the caller moves
 * the start later. Errors stay inside the phrase: every phrase starts at its measured time.
 */
object WordTimingEstimator {
    /** Energy gating misses the soft onset of the first word; start a little earlier. */
    private const val ONSET_PAD_MS = 80L
    private const val PER_WORD_WEIGHT = 2

    /** Fewer partials than this carry too little timing information. */
    private const val MIN_PROGRESS_POINTS = 3

    fun tokenize(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotBlank() }

    fun estimate(text: String, phraseStartMs: Long, voicedStartMs: Long, voicedEndMs: Long): List<Pair<String, Long>> {
        val tokens = tokenize(text)
        if (tokens.isEmpty()) return emptyList()
        val first = (voicedStartMs - ONSET_PAD_MS).coerceAtLeast(phraseStartMs)
        val times = shareByLength(tokens, voicedStartMs, voicedEndMs.coerceAtLeast(voicedStartMs))
        times[0] = first
        return tokens.zip(times.toList())
    }

    /**
     * Where the first word sits in the audio according to when it first appeared in partial results:
     * the recognizer works through a phrase at a steady pace, so arrival time maps onto audio time.
     * Not corrected for the recognizer's latency; [OnsetCalibrator] does that.
     *
     * [processingMs] is the time from the first to the last response, spanning the phrase's whole
     * audio, [phraseStartMs]..[phraseEndMs]. Returns null with too few partials.
     */
    fun firstWordFromProgress(
        progress: List<RecognitionProgress>,
        processingMs: Long,
        phraseStartMs: Long,
        phraseEndMs: Long,
    ): Long? {
        if (processingMs <= 0 || progress.size < MIN_PROGRESS_POINTS) return null
        val first = progress.filter { it.wordCount > 0 }.minByOrNull { it.atMs } ?: return null
        val fraction = first.atMs.toDouble() / processingMs
        return phraseStartMs + ((phraseEndMs - phraseStartMs) * fraction).toLong()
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
