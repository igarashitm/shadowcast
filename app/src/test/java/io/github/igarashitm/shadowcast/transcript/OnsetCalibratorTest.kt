package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Test

class OnsetCalibratorTest {
    @Test
    fun learnsLagFromPhrasesThatStartWithSpeech() {
        val calibrator = OnsetCalibrator(defaultLagMs = 1_200)
        // Lags seen on device for ordinary phrases.
        for ((i, lag) in listOf(1_050L, 1_700L, 1_100L, 1_350L, 900L).withIndex()) {
            val voiced = 10_000L * (i + 1)
            calibrator.learn(voiced + lag, voiced)
        }
        assertEquals(1_100L, calibrator.lagMs)
    }

    @Test
    fun musicIntroDoesNotSkewTheLag() {
        val calibrator = OnsetCalibrator(defaultLagMs = 1_100)
        // Energy detector says "voiced from 20 ms" (it's music); the first word appeared ~4.5 s in.
        calibrator.learn(rawFirstWordMs = 4_500, voicedStartMs = 20)
        assertEquals(1_100L, calibrator.lagMs)
    }

    @Test
    fun ordinaryLateishPartialIsLearned() {
        val calibrator = OnsetCalibrator(defaultLagMs = 1_100)
        calibrator.learn(rawFirstWordMs = 31_800, voicedStartMs = 30_000)
        assertEquals(1_800L, calibrator.lagMs)
    }
}
