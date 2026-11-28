package io.github.igarashitm.shadowcast.audio

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinearResamplerTest {
    @Test
    fun downsamplesToExpectedLengthAcrossChunks() {
        val resampler = LinearResampler(inRate = 48_000, outRate = 16_000)
        var total = 0
        repeat(100) { total += resampler.process(FloatArray(1_000) { 0.5f }).size }
        // 100k input samples at 48 kHz -> ~33,333 output samples at 16 kHz.
        assertTrue("got $total", abs(total - 33_333) <= 2)
    }

    @Test
    fun preservesConstantLevel() {
        val out = LinearResampler(44_100, 16_000).process(FloatArray(4_410) { 0.5f })
        assertTrue(out.all { abs(it - (0.5f * Short.MAX_VALUE).toInt()) <= 1 })
    }

    @Test
    fun sameRateIsPassThroughExceptLastSampleHeldForNextChunk() {
        val r = LinearResampler(16_000, 16_000)
        val first = r.process(floatArrayOf(0f, 0.5f, -0.5f))
        assertEquals(2, first.size)
        val second = r.process(floatArrayOf(0.25f))
        assertEquals(1, second.size)
        assertEquals((-0.5f * Short.MAX_VALUE).toInt().toShort(), second[0])
    }

    @Test
    fun clampsOutOfRangeInput() {
        val out = LinearResampler(16_000, 16_000).process(floatArrayOf(2f, -2f, 0f))
        assertEquals(Short.MAX_VALUE, out[0])
        assertEquals(Short.MIN_VALUE, out[1])
    }
}
