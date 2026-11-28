package io.github.igarashitm.shadowcast.transcript

/**
 * Decides whether a phrase starts with something other than speech (music, a jingle), using when
 * its first word showed up in partial results.
 *
 * Partials always arrive somewhat after the words they contain; on device this lag was ~1.1 s of
 * audio, varying ±0.5 s. So the lag is learned from phrases that start with speech (where the
 * energy-based voiced start is right), and only a first word that still lands more than
 * [leadInThresholdMs] after the voiced start, once corrected for the lag, counts as a lead-in.
 */
class OnsetCalibrator(
    private val defaultLagMs: Long = 1_200,
    private val leadInThresholdMs: Long = 1_200,
    private val window: Int = 15,
) {
    private val recentLags = ArrayDeque<Long>()

    /** Current lag estimate: the median of recent phrases, or the default before any. */
    val lagMs: Long
        get() = if (recentLags.isEmpty()) defaultLagMs else recentLags.sorted()[recentLags.size / 2]

    /**
     * Where the first word sits once corrected for the lag, without learning from it: for phrases
     * that are probably mostly music, which would skew the lag.
     */
    fun correct(rawFirstWordMs: Long): Long = rawFirstWordMs - lagMs

    /**
     * Returns where speech really starts if [rawFirstWordMs] (from [WordTimingEstimator.firstWordFromProgress])
     * shows a lead-in before it, or null when the phrase starts with speech at [voicedStartMs].
     */
    fun leadInEnd(rawFirstWordMs: Long, voicedStartMs: Long): Long? {
        val corrected = rawFirstWordMs - lagMs
        if (corrected - voicedStartMs > leadInThresholdMs) return corrected
        recentLags.addLast(rawFirstWordMs - voicedStartMs)
        if (recentLags.size > window) recentLags.removeFirst()
        return null
    }
}
