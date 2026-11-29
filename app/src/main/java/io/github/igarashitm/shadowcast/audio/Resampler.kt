package io.github.igarashitm.shadowcast.audio

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Streaming resampler for mono float samples in [-1, 1] to 16 kHz, with a windowed-sinc low-pass
 * filter.
 *
 * It replaced plain linear interpolation (#41 device findings): podcasts are 44.1/48 kHz and
 * mastered with plenty of energy above 8 kHz, which linear interpolation folds back into the
 * 0–8 kHz band. Speech recognition coped, but speaker embeddings summarize the spectral envelope,
 * and the same aliased sibilance and "air" on every voice is a likely reason all hosts of real
 * episodes came out 0.89–0.95 alike, while the synthetic test podcast (little energy above
 * 8 kHz) separated well. Each output sample is a Blackman-windowed sinc over the input around its
 * position, with the cutoff just below the output's Nyquist frequency.
 *
 * Output sample n is input time n / outRate exactly, so timings match the linear version; the
 * filter looks [halfWidth] input samples ahead, which are held until the next chunk (the last
 * few milliseconds of a stream are not emitted). Equal rates pass straight through.
 */
class Resampler(inRate: Int, private val outRate: Int = TARGET_SAMPLE_RATE, zeroCrossings: Int = ZERO_CROSSINGS) {
    private val step = inRate.toDouble() / outRate
    private val passThrough = inRate == outRate

    /** The filter cutoff as a share of the input's Nyquist frequency. */
    private val cutoff = (if (step > 1) 1 / step else 1.0) * CUTOFF_MARGIN
    private val halfWidth = ceil(zeroCrossings / cutoff).toInt()

    /** Input not yet consumed, starting at absolute input index [bufferStart]. */
    private var buffer = FloatArray(0)
    private var bufferStart = -halfWidth.toLong()
    private var next = 0L

    /**
     * The kernel for [PHASES] fractional positions, [taps] weights each: computing sines per tap
     * would cost more than decoding.
     */
    private val taps = 2 * halfWidth
    private val table = Array(PHASES) { phase ->
        val frac = phase.toDouble() / PHASES
        FloatArray(taps) { m -> kernel(frac + halfWidth - 1 - m).toFloat() }
    }

    init {
        buffer = FloatArray(halfWidth)
    }

    fun process(input: FloatArray): ShortArray {
        if (passThrough) return ShortArray(input.size) { toShort(input[it]) }
        buffer += input
        val bufferEnd = bufferStart + buffer.size
        val out = ArrayList<Short>((input.size / step).toInt() + 2)
        while (true) {
            val position = next * step
            val center = floor(position).toLong()
            if (center + halfWidth >= bufferEnd) break
            val weights = table[((position - center) * PHASES).toInt().coerceIn(0, PHASES - 1)]
            val first = (center - halfWidth + 1 - bufferStart).toInt()
            var sum = 0f
            for (m in 0 until taps) {
                val i = first + m
                if (i >= 0) sum += buffer[i] * weights[m]
            }
            out += toShort(sum)
            next++
        }
        val keepFrom = floor(next * step).toLong() - halfWidth
        val drop = (keepFrom - bufferStart).toInt().coerceIn(0, buffer.size)
        if (drop > 0) {
            buffer = buffer.copyOfRange(drop, buffer.size)
            bufferStart += drop
        }
        return out.toShortArray()
    }

    /** The low-pass kernel at [t] input samples from the output position, normalized to unit gain. */
    private fun kernel(t: Double): Double {
        if (t <= -halfWidth || t >= halfWidth) return 0.0
        val x = PI * cutoff * t
        val sinc = if (x == 0.0) 1.0 else sin(x) / x
        val w = 2 * PI * (t / (2 * halfWidth) + 0.5)
        val blackman = 0.42 - 0.5 * cos(w) + 0.08 * cos(2 * w)
        return cutoff * sinc * blackman
    }

    private fun toShort(v: Float): Short =
        (v * Short.MAX_VALUE).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    companion object {
        /** ML Kit speech recognition expects 16 kHz, 16-bit, mono PCM for raw input. */
        const val TARGET_SAMPLE_RATE = 16_000

        private const val ZERO_CROSSINGS = 8
        private const val CUTOFF_MARGIN = 0.9
        private const val PHASES = 256
    }
}
