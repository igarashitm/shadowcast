package io.github.igarashitm.shadowcast.asr

/**
 * Which Parakeet model to recommend on this device (#40), and why, in words the first-use prompt
 * and Settings show.
 *
 * Memory decides first. The 0.6B model peaked at 1.04 GB of resident memory on the TB336FU
 * (MediaTek MT8755), the 110M one at 683 MB. Android reports a little less than the installed RAM
 * as `totalMem` (a 4 GB device reports about 3.6–3.8 GB), so [MIN_MEMORY_BYTES] at 3 GiB lets a
 * 4 GB device run 0.6B with room for the system and the player, and keeps 3 GB and smaller devices
 * on 110M, where 1 GB would be a third of everything.
 *
 * Speed decides next, from what this device measured: the 0.6B model ran at a real-time factor of
 * 0.22 on the TB336FU, the 110M one at 0.07, about [LARGE_TO_SMALL_SPEED] times faster. A device
 * whose measured 0.6B factor is above [MAX_LARGE_RTF], or whose 110M factor predicts that, gets
 * 110M: it would still keep up, but transcribing ahead and speaker labels share the processor. The
 * TB336FU passes with a wide margin. Before anything was measured, memory alone decides, and the
 * [SpeedWatch] measures the first phrases of whichever model runs and offers the smaller one if it
 * turns out slow.
 */
object ModelAdvisor {
    const val MIN_MEMORY_BYTES = 3L * 1024 * 1024 * 1024
    const val LARGE_TO_SMALL_SPEED = 3.2
    const val MAX_LARGE_RTF = 0.6

    data class Advice(val model: AsrModel, val reason: String)

    fun advise(totalMemBytes: Long, smallRtf: Double?, largeRtf: Double?): Advice {
        val memory = "%.1f GB".format(totalMemBytes / 1e9)
        if (totalMemBytes < MIN_MEMORY_BYTES) {
            return Advice(
                AsrModels.PARAKEET_SMALL,
                "This device has $memory of memory; High accuracy needs about 1 GB of it while transcribing.",
            )
        }
        val expectedLarge = largeRtf ?: smallRtf?.let { it * LARGE_TO_SMALL_SPEED }
        if (expectedLarge != null && expectedLarge > MAX_LARGE_RTF) {
            val measured = if (largeRtf != null) "High accuracy took" else "High accuracy would take about"
            return Advice(
                AsrModels.PARAKEET_SMALL,
                "$measured %.1f s per 1 s of audio here; Standard keeps transcription ahead of playback."
                    .format(expectedLarge),
            )
        }
        val speed = expectedLarge?.let {
            " and should transcribe at about %.1f s per 1 s of audio".format(it)
        }.orEmpty()
        return Advice(AsrModels.PARAKEET_LARGE, "This device has $memory of memory$speed.")
    }
}
