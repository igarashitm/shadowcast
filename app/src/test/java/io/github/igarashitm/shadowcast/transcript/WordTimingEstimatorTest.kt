package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordTimingEstimatorTest {
    @Test
    fun emptyTextGivesNoWords() {
        assertTrue(WordTimingEstimator.estimate("   ", 0, 100, 1000).isEmpty())
    }

    @Test
    fun firstWordStartsSlightlyBeforeVoicedStart() {
        val words = WordTimingEstimator.estimate(
            "hello world",
            phraseStartMs = 1_000,
            voicedStartMs = 1_300,
            voicedEndMs = 2_300,
        )
        assertEquals(1_220L, words[0].second)
    }

    @Test
    fun onsetPadNeverGoesBeforePhraseStart() {
        val words = WordTimingEstimator.estimate(
            "hi",
            phraseStartMs = 1_000,
            voicedStartMs = 1_020,
            voicedEndMs = 1_500,
        )
        assertEquals(1_000L, words[0].second)
    }

    @Test
    fun timeIsSharedByWordLength() {
        // weights: "a"=1+2=3, "bbbbbbb"=7+2=9, "c"=3 -> total 15 over a 1500 ms span
        val words = WordTimingEstimator.estimate("a bbbbbbb c", 0, 0, 1_500)
        assertEquals(listOf("a", "bbbbbbb", "c"), words.map { it.first })
        assertEquals(300L, words[1].second)
        assertEquals(1_200L, words[2].second)
    }

    @Test
    fun startTimesIncreaseAndStayInsidePhrase() {
        val words = WordTimingEstimator.estimate("so let's wrap our heads around this, okay?", 5_000, 5_200, 8_000)
        val starts = words.map { it.second }
        assertEquals(starts.sorted(), starts)
        assertTrue(starts.all { it in 5_000L..8_000L })
    }

    @Test
    fun firstWordFromProgressMapsArrivalTimeOntoAudio() {
        // 10 s phrase processed in 1 s; the first word appeared 40% of the way through.
        val progress = listOf(
            RecognitionProgress(100, 0),
            RecognitionProgress(400, 1),
            RecognitionProgress(600, 3),
            RecognitionProgress(1_000, 6),
        )
        assertEquals(24_000L, WordTimingEstimator.firstWordFromProgress(progress, 1_000, 20_000, 30_000))
    }

    @Test
    fun tooFewPartialsGiveNoFirstWord() {
        assertNull(WordTimingEstimator.firstWordFromProgress(listOf(RecognitionProgress(500, 2)), 500, 0, 2_000))
    }
}
