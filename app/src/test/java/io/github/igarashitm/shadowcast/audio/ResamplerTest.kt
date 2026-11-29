package io.github.igarashitm.shadowcast.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResamplerTest {
    private fun tone(hz: Double, rate: Int, n: Int, offset: Int = 0) =
        FloatArray(n) { (0.5 * sin(2 * PI * hz * (it + offset) / rate)).toFloat() }

    private fun rms(samples: ShortArray, skip: Int = 200): Double {
        val body = samples.drop(skip).takeLast(samples.size - 2 * skip)
        return sqrt(body.sumOf { (it / 32_768.0) * (it / 32_768.0) } / body.size)
    }

    @Test
    fun downsamplesToExpectedLengthAcrossChunks() {
        val resampler = Resampler(inRate = 48_000, outRate = 16_000)
        var total = 0
        repeat(100) { total += resampler.process(FloatArray(1_000) { 0.5f }).size }
        val heldBack = 48
        assertTrue("got $total", abs(total - 33_333) <= heldBack)
    }

    @Test
    fun preservesConstantLevel() {
        val out = Resampler(44_100, 16_000).process(FloatArray(44_100) { 0.5f })
        assertTrue(out.drop(100).all { abs(it - (0.5f * Short.MAX_VALUE).toInt()) <= 40 })
    }

    @Test
    fun speechBandPassesAndHighFrequenciesDontFoldBack() {
        val speech = Resampler(48_000, 16_000).process(tone(1_000.0, 48_000, 48_000))
        assertEquals(0.5 / sqrt(2.0), rms(speech), 0.02)
        val air = Resampler(48_000, 16_000).process(tone(11_000.0, 48_000, 48_000))
        assertTrue("an 11 kHz tone would alias to 5 kHz: rms ${rms(air)}", rms(air) < 0.01)
    }

    @Test
    fun chunkingDoesntChangeTheOutput() {
        val input = tone(440.0, 44_100, 20_000)
        val whole = Resampler(44_100).process(input)
        val chunked = Resampler(44_100).let { r ->
            input.toList().chunked(777).flatMap { r.process(it.toFloatArray()).toList() }
        }
        assertEquals(whole.toList(), chunked.take(whole.size))
    }

    @Test
    fun outputSamplesStayAtTheirInputTime() {
        val rate = 48_000
        val input = FloatArray(rate) { if (it == 24_000) 1f else 0f }
        val out = Resampler(rate).process(input)
        val peak = out.indices.maxBy { out[it] }
        assertEquals(8_000, peak)
    }

    @Test
    fun sameRatePassesThrough() {
        val out = Resampler(16_000, 16_000).process(floatArrayOf(0f, 0.5f, -0.5f, 2f, -2f))
        assertEquals(listOf(0, 16_384, -16_383, 32_767, -32_768), out.map { it.toInt() })
    }

    @Test
    fun anHourDecodesQuickly() {
        val r = Resampler(48_000)
        val chunk = tone(300.0, 48_000, 48_000)
        val started = System.nanoTime()
        repeat(60) { r.process(chunk) }
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("a minute of 48 kHz audio took $ms ms", ms < 2_000)
    }
}
