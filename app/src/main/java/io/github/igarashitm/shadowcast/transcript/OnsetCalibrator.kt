package io.github.igarashitm.shadowcast.transcript

/**
 * Learns how late partial results arrive compared to the words they contain.
 *
 * On device this lag was ~1.1 s of audio, varying ±0.5 s. It is learned from phrases that start
 * with speech, where the energy-based voiced start is right. [WordTimingEstimator.checkpoints]
 * subtracts it before deciding whether a word follows music. A phrase that came back as final text
 * only (Gemini Nano) teaches nothing: [WordTimingEstimator.firstWordFromProgress] is null for it.
 */
class OnsetCalibrator(private val defaultLagMs: Long = 1_200, private val window: Int = 15) {
    private val recentLags = ArrayDeque<Long>()

    /** Current lag estimate: the median of recent phrases, or the default before any. */
    val lagMs: Long
        get() = if (recentLags.isEmpty()) defaultLagMs else recentLags.sorted()[recentLags.size / 2]

    /**
     * Learns from a phrase whose first word appeared at [rawFirstWordMs] (from
     * [WordTimingEstimator.firstWordFromProgress]). Ignored when that word still lands more than
     * [WordTimingEstimator.GAP_THRESHOLD_MS] after [voicedStartMs] once corrected: that is music
     * before the speech, not lag. Callers skip sparse phrases, which are mostly music too.
     */
    fun learn(rawFirstWordMs: Long, voicedStartMs: Long) {
        if (rawFirstWordMs - lagMs - voicedStartMs > WordTimingEstimator.GAP_THRESHOLD_MS) return
        recentLags.addLast(rawFirstWordMs - voicedStartMs)
        if (recentLags.size > window) recentLags.removeFirst()
    }
}
