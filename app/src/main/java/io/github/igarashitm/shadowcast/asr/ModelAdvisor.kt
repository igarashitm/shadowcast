package io.github.igarashitm.shadowcast.asr

/**
 * Which Parakeet model the first-use prompt and Settings recommend (#40), and what to know before
 * choosing the larger one on this device.
 *
 * The recommendation is the 110M model (Standard) everywhere. Without the words a transcript lacks,
 * both models had a word error rate of 3.8% on a 20-minute interview on the Pixel, and on the
 * TB336FU a podcast episode gave 9.8% (0.6B) and 10.5% (110M). For that the 110M one is a 136 MB
 * download instead of 661 MB, and on the Pixel it took 21 s instead of 67 s, loaded in 1 s instead
 * of 17 s and peaked at 830 MB instead of 1636 MB. The 0.6B model (High accuracy) is better with
 * names and numbers, so it stays a choice; whoever chose or downloaded it keeps it.
 *
 * [caution] warns where that choice is a poor fit. Memory comes first: the 0.6B model peaked at
 * 1.04 GB of resident memory on the TB336FU, the 110M one at 683 MB. Android reports a little less
 * than the installed RAM as `totalMem` (a 4 GB device reports about 3.6–3.8 GB), so
 * [MIN_MEMORY_BYTES] at 3 GiB lets a 4 GB device run 0.6B with room for the system and the player,
 * and warns on 3 GB and smaller devices, where 1 GB would be a third of everything.
 *
 * Speed is next, from what this device measured: the 0.6B model ran at a real-time factor of 0.22
 * on the TB336FU, the 110M one at 0.07, about [LARGE_TO_SMALL_SPEED] times faster. A device whose
 * measured 0.6B factor is above [MAX_LARGE_RTF], or whose 110M factor predicts that, gets a
 * warning: it would still keep up, but transcribing ahead and speaker labels share the processor.
 * Before anything was measured there is none, and the [SpeedWatch] offers the smaller model if the
 * larger one turns out slow.
 */
object ModelAdvisor {
    const val MIN_MEMORY_BYTES = 3L * 1024 * 1024 * 1024
    const val LARGE_TO_SMALL_SPEED = 3.2
    const val MAX_LARGE_RTF = 0.6

    /** The model recommended on every device. */
    val RECOMMENDED: AsrModel get() = AsrModels.PARAKEET_SMALL

    /** Why High accuracy is a poor fit here, worded by the UI in the device's language (#64). */
    sealed interface Caution {
        /** [memoryBytes] is too little for High accuracy, which needs about 1 GB while transcribing. */
        data class LowMemory(val memoryBytes: Long) : Caution

        /** High accuracy takes [rtf] s per 1 s of audio here, [measured] or predicted from Standard. */
        data class Slow(val rtf: Double, val measured: Boolean) : Caution
    }

    /** What speaks against High accuracy on a device with [totalMemBytes] and these measured speeds, or null. */
    fun caution(totalMemBytes: Long, smallRtf: Double?, largeRtf: Double?): Caution? {
        if (totalMemBytes < MIN_MEMORY_BYTES) return Caution.LowMemory(totalMemBytes)
        val expectedLarge = largeRtf ?: smallRtf?.let { it * LARGE_TO_SMALL_SPEED } ?: return null
        return Caution.Slow(expectedLarge, measured = largeRtf != null).takeIf { expectedLarge > MAX_LARGE_RTF }
    }
}
