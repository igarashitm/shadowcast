package io.github.igarashitm.shadowcast.transcript

/**
 * Estimates per-word start times inside a phrase whose speech spans [voicedStartMs]..[voicedEndMs].
 *
 * Within one short phrase speaking rate is fairly even, so time is shared out by word length
 * (letters plus a fixed cost per word for the gap and onset). Errors stay inside the phrase:
 * every phrase starts at its measured time.
 */
object WordTimingEstimator {
    /** Energy gating misses the soft onset of the first word; start a little earlier. */
    private const val ONSET_PAD_MS = 80L
    private const val PER_WORD_WEIGHT = 2

    fun estimate(text: String, phraseStartMs: Long, voicedStartMs: Long, voicedEndMs: Long): List<Pair<String, Long>> {
        val tokens = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()

        val weights = tokens.map { token -> token.count { it.isLetterOrDigit() } + PER_WORD_WEIGHT }
        val total = weights.sum().toDouble()
        val span = (voicedEndMs - voicedStartMs).coerceAtLeast(1)

        var cumulative = 0
        return tokens.mapIndexed { i, token ->
            val start = if (i == 0) {
                (voicedStartMs - ONSET_PAD_MS).coerceAtLeast(phraseStartMs)
            } else {
                voicedStartMs + (span * (cumulative / total)).toLong()
            }
            cumulative += weights[i]
            token to start
        }
    }
}
