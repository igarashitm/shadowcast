package io.github.igarashitm.shadowcast.asr

/**
 * Watches how fast the recognizer keeps up (#40): the real-time factor (processing time over audio
 * time) of the last [window] phrases. A model too heavy for the device shows up here first, so
 * when the factor stays above [threshold] over at least [minAudioMs] of audio, [add] reports it
 * once, and the app offers the smaller model. Short phrases alone can't trigger it, and a single
 * slow phrase (the first one, while the model warms up) is averaged away.
 */
class SpeedWatch(
    private val window: Int = WINDOW,
    private val threshold: Double = SLOW_RTF,
    private val minAudioMs: Long = MIN_AUDIO_MS,
) {
    private val recent = ArrayDeque<Pair<Long, Long>>()
    private var reported = false
    private var totalAudioMs = 0L
    private var totalProcessingMs = 0L

    /** The real-time factor over the recent window, or null before any audio. */
    val recentFactor: Double?
        get() = recent.sumOf { it.first }.takeIf { it > 0 }?.let { audio ->
            recent.sumOf { it.second }.toDouble() /
                audio
        }

    /** The real-time factor over everything so far, or null before any audio. */
    val overallFactor: Double? get() = totalAudioMs.takeIf { it > 0 }?.let { totalProcessingMs.toDouble() / it }

    /** Adds one phrase; true the first time the recent factor is sustained above the threshold. */
    fun add(audioMs: Long, processingMs: Long): Boolean {
        if (audioMs <= 0) return false
        recent.addLast(audioMs to processingMs)
        while (recent.size > window) recent.removeFirst()
        totalAudioMs += audioMs
        totalProcessingMs += processingMs
        val slow = recent.size == window && recent.sumOf { it.first } >= minAudioMs && (recentFactor ?: 0.0) > threshold
        if (!slow || reported) return false
        reported = true
        return true
    }

    companion object {
        const val WINDOW = 10
        const val SLOW_RTF = 0.8
        const val MIN_AUDIO_MS = 30_000L
    }
}
