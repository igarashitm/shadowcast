package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnsetCalibratorTest {
    @Test
    fun learnsLagFromPhrasesThatStartWithSpeech() {
        val calibrator = OnsetCalibrator(defaultLagMs = 1_200)
        // Lags seen on device for ordinary phrases.
        listOf(1_050L, 1_700L, 1_100L, 1_350L, 900L).forEachIndexed { i, lag ->
            val voiced = 10_000L * (i + 1)
            assertNull(calibrator.leadInEnd(voiced + lag, voiced))
        }
        assertEquals(1_100L, calibrator.lagMs)
    }

    @Test
    fun detectsMusicIntro() {
        val calibrator = OnsetCalibrator(defaultLagMs = 1_100)
        // Energy detector says "voiced from 20 ms" (it's music); the first word appeared ~4.5 s in.
        assertEquals(3_400L, calibrator.leadInEnd(rawFirstWordMs = 4_500, voicedStartMs = 20))
        // A lead-in doesn't skew the learned lag.
        assertEquals(1_100L, calibrator.lagMs)
    }

    @Test
    fun ordinaryLateishPartialIsNotALeadIn() {
        assertNull(OnsetCalibrator(defaultLagMs = 1_100).leadInEnd(rawFirstWordMs = 31_800, voicedStartMs = 30_000))
    }

    @Test
    fun correctingDoesNotLearn() {
        val calibrator = OnsetCalibrator(defaultLagMs = 1_200)
        assertEquals(8_800L, calibrator.correct(10_000))
        assertNull(calibrator.leadInEnd(rawFirstWordMs = 20_500, voicedStartMs = 20_000))
        assertEquals(500L, calibrator.lagMs)
        assertEquals(9_500L, calibrator.correct(10_000))
    }
}
