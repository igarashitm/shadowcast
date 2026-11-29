package io.github.igarashitm.shadowcast.speaker

/**
 * The part of a phrase its voice embedding is computed from (#41): the middle [MAX_MS] at most.
 * On the TB336FU embedding whole phrases took 270–1360 ms each, more than Parakeet's recognition
 * (140–730 ms), and the cost grows with the phrase; a few seconds carry the voice as well as the
 * whole phrase does (speaker models are usually evaluated on 3 s segments). The middle avoids the
 * edges, where the phrase segmenter's cut may still hold the previous speaker's tail or a breath.
 */
object EmbeddingWindow {
    const val MAX_MS = 3_000L
    private const val SAMPLES_PER_MS = 16

    fun middle(samples: ShortArray, maxMs: Long = MAX_MS): ShortArray {
        val max = (maxMs * SAMPLES_PER_MS).toInt()
        if (samples.size <= max) return samples
        val from = (samples.size - max) / 2
        return samples.copyOfRange(from, from + max)
    }

    /** The audio span ([startMs], [endMs]) [middle] takes from a phrase there. */
    fun middle(startMs: Long, endMs: Long, maxMs: Long = MAX_MS): Pair<Long, Long> {
        if (endMs - startMs <= maxMs) return startMs to endMs
        val from = startMs + (endMs - startMs - maxMs) / 2
        return from to from + maxMs
    }
}
