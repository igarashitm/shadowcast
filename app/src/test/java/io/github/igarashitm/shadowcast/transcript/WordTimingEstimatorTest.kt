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
    fun progressPlacesFirstWordAfterLeadingMusic() {
        // 10 s phrase processed in 1 s; the first word only appears 40% of the way through processing,
        // i.e. after ~4 s of music, although the energy detector called the whole phrase voiced.
        val progress = listOf(
            RecognitionProgress(400, 1),
            RecognitionProgress(600, 3),
            RecognitionProgress(800, 5),
            RecognitionProgress(1_000, 6),
        )
        val words = WordTimingEstimator.estimateFromProgress(
            text = "welcome back to the show everyone",
            progress = progress,
            processingMs = 1_000,
            phraseStartMs = 0,
            phraseEndMs = 10_000,
            voicedStartMs = 0,
            voicedEndMs = 10_000,
        )!!
        assertEquals(3_800L, words[0].second) // 4,000 ms minus recognizer lag
        val starts = words.map { it.second }
        assertEquals(starts.sorted(), starts)
        assertTrue(starts.all { it in 0L..10_000L })
    }

    @Test
    fun progressIgnoresRevisionsToFewerWords() {
        val progress = listOf(
            RecognitionProgress(100, 2),
            RecognitionProgress(200, 1),
            RecognitionProgress(300, 3),
        )
        val words = WordTimingEstimator.estimateFromProgress("a b c", progress, 300, 0, 3_000, 0, 3_000)!!
        assertEquals(listOf(800L, 800L, 2_800L), words.map { it.second })
    }

    @Test
    fun tooFewPartialsFallsBack() {
        val words = WordTimingEstimator.estimateFromProgress(
            "hello there",
            listOf(RecognitionProgress(500, 2)),
            500,
            0,
            2_000,
            0,
            2_000,
        )
        assertNull(words)
    }

    @Test
    fun wordsMissingFromPartialsShareTheRest() {
        val progress = listOf(RecognitionProgress(0, 1), RecognitionProgress(100, 1), RecognitionProgress(200, 2))
        val words = WordTimingEstimator.estimateFromProgress(
            "one two three four",
            progress,
            1_000,
            0,
            4_000,
            0,
            4_000,
        )!!
        assertEquals(4, words.size)
        val starts = words.map { it.second }
        assertEquals(starts.sorted(), starts)
        assertTrue(starts.last() < 4_000)
    }
}
