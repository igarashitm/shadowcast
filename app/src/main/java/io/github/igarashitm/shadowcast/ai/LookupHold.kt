package io.github.igarashitm.shadowcast.ai

/**
 * When a transcription waits before taking the memory back from an on-device lookup model (#93).
 * The two don't fit together on a 4 GB device, and the next phrase used to close the model as soon
 * as it had answered, so every lookup during a transcription loaded it again (8 s).
 *
 * The transcription waits while the lookup card is open and [AFTER_CLOSE_MS] after, for the next
 * word. Playback comes first: with less than [MIN_LEAD_MS] of transcript left ahead of it, nothing
 * waits. The model's own idle time bounds the wait, as [OnDeviceLookupModel] asks only while it is loaded.
 */
class LookupHold(private val clock: () -> Long = System::currentTimeMillis) {
    private var open = false
    private var closedAt: Long? = null

    /**
     * How long playback can go on before it reaches the end of what is transcribed, at its speed;
     * null when nothing plays or the episode playing isn't being transcribed.
     */
    @Volatile
    var leadMs: () -> Long? = { null }

    @Synchronized
    fun cardOpen(open: Boolean) {
        if (this.open && !open) closedAt = clock()
        this.open = open
    }

    @Synchronized
    fun holds(): Boolean {
        val wanted = open || closedAt?.let { clock() - it < AFTER_CLOSE_MS } == true
        return wanted && (leadMs() ?: Long.MAX_VALUE) >= MIN_LEAD_MS
    }

    companion object {
        const val AFTER_CLOSE_MS = 5_000L

        /** Enough to load the larger Parakeet model again (9.4 s on the TB336FU) and get ahead. */
        const val MIN_LEAD_MS = 30_000L

        /** [leadMs] for playback at [positionMs] and [speed], transcribed up to [transcribedMs]. */
        fun lead(transcribedMs: Long, positionMs: Long, speed: Float): Long =
            ((transcribedMs - positionMs) / speed.coerceAtLeast(0.1f)).toLong()
    }
}
