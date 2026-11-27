package io.github.igarashitm.shadowcast.audio

import kotlin.math.roundToInt

/**
 * Streaming linear-interpolation resampler for mono float samples in [-1, 1].
 *
 * Linear interpolation is crude for music, but fine for feeding speech to a recognizer:
 * podcasts are typically 44.1/48 kHz and we only need the 0–8 kHz band.
 * State carries across [process] calls so chunk boundaries don't cause clicks or drift.
 */
class LinearResampler(inRate: Int, private val outRate: Int = TARGET_SAMPLE_RATE) {
    private val step = inRate.toDouble() / outRate

    // Read position relative to the start of the current input chunk. -1 refers to [prev].
    private var pos = 0.0
    private var prev = 0f

    fun process(input: FloatArray): ShortArray {
        val n = input.size
        if (n == 0) return ShortArray(0)
        val estimate = ((n - pos) / step).toInt() + 2
        val out = ShortArray(estimate.coerceAtLeast(0))
        var count = 0
        while (pos < n - 1) {
            val i = kotlin.math.floor(pos).toInt()
            val frac = (pos - i).toFloat()
            val a = if (i < 0) prev else input[i]
            val b = input[i + 1]
            out[count++] = toShort(a + (b - a) * frac)
            pos += step
        }
        pos -= n
        prev = input[n - 1]
        return if (count == out.size) out else out.copyOf(count)
    }

    private fun toShort(v: Float): Short =
        (v * Short.MAX_VALUE).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    companion object {
        /** ML Kit speech recognition expects 16 kHz, 16-bit, mono PCM for raw input. */
        const val TARGET_SAMPLE_RATE = 16_000
    }
}
