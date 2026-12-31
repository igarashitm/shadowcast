package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordTimingEstimatorTest {
    private fun starts(
        text: String,
        phraseStartMs: Long,
        voicedStartMs: Long,
        voicedEndMs: Long,
        checkpoints: List<Checkpoint> = emptyList(),
    ) = WordTimingEstimator.estimate(text, phraseStartMs, voicedStartMs, voicedEndMs, checkpoints).words.map {
        it.second
    }

    @Test
    fun emptyTextGivesNoWords() {
        assertTrue(WordTimingEstimator.estimate("   ", 0, 100, 1000).words.isEmpty())
    }

    @Test
    fun firstWordStartsSlightlyBeforeVoicedStart() {
        assertEquals(1_220L, starts("hello world", 1_000, 1_300, 2_300)[0])
    }

    @Test
    fun onsetPadNeverGoesBeforePhraseStart() {
        assertEquals(1_000L, starts("hi", 1_000, 1_020, 1_500)[0])
    }

    @Test
    fun timeIsSharedByWordLength() {
        // weights: "a"=1+2=3, "bbbbbbb"=7+2=9, "c"=3 -> total 15 over a 1500 ms span
        val words = WordTimingEstimator.estimate("a bbbbbbb c", 0, 0, 1_500).words
        assertEquals(listOf("a", "bbbbbbb", "c"), words.map { it.first })
        assertEquals(listOf(0L, 300L, 1_200L), words.map { it.second })
    }

    @Test
    fun startTimesIncreaseAndStayInsidePhrase() {
        val starts = starts("so let's wrap our heads around this, okay?", 5_000, 5_200, 8_000)
        assertEquals(starts.sorted(), starts)
        assertTrue(starts.all { it in 5_000L..8_000L })
    }

    @Test
    fun ordinarySpeechIsNotSparse() {
        // 8 words, weights 48 -> at most 5.3 s when spoken slowly; 3 s is normal speech.
        assertFalse(WordTimingEstimator.isSparse("so let's wrap our heads around this, okay?", 5_200, 8_200))
        assertFalse(WordTimingEstimator.isSparse("", 0, 10_000))
    }

    @Test
    fun fewWordsOverLongMusicArePacked() {
        // "so many people": weights 4 + 6 + 8 = 18 -> 1980 ms, but voiced (music) for 12 s.
        assertTrue(WordTimingEstimator.isSparse("so many people", 627_000, 639_000))
        assertEquals(listOf(626_920L, 627_440L, 628_100L), starts("so many people", 624_660, 627_000, 639_000))
    }

    @Test
    fun lateFirstWordIsALeadIn() {
        val estimate = WordTimingEstimator.estimate(
            "yeah",
            1_150_900,
            1_150_900,
            1_159_320,
            listOf(Checkpoint(0, 1_155_000)),
        )
        assertEquals(listOf(Anchor(0, 1_155_000, 1_150_900)), estimate.anchors)
        assertEquals(1_154_920L, estimate.words.single().second)
    }

    @Test
    fun leadInLeavesRoomForTheWords() {
        // "yeah" needs 660 ms; a checkpoint near the end can't push it past the voiced end.
        assertEquals(listOf(4_260L), starts("yeah", 0, 1_000, 5_000, listOf(Checkpoint(0, 4_900))))
        assertEquals(listOf(920L), starts("yeah", 0, 1_000, 5_000, listOf(Checkpoint(0, 200))))
    }

    @Test
    fun smallDeviationsLeaveTheSpreadAlone() {
        // Partials are ±0.5 s noisy; within the threshold the length-based spread wins.
        val checkpoints = listOf(Checkpoint(0, 500), Checkpoint(1, 1_000))
        val estimate = WordTimingEstimator.estimate("a bbbbbbb c", 0, 0, 1_500, checkpoints)
        assertTrue(estimate.anchors.isEmpty())
        assertEquals(listOf(0L, 300L, 1_200L), estimate.words.map { it.second })
    }

    @Test
    fun musicInsideAPhraseHoldsTheHighlight() {
        // Shaped like a device log: BGM from 30.4 s with a made-up "Yeah." over it, the host from 36.1 s.
        val text = "Yeah. It's around the house. So over 4th of July weekend, especially when there's legal"
        val checkpoints = listOf(Checkpoint(0, 31_740), Checkpoint(1, 36_100), Checkpoint(5, 37_900))
        val estimate = WordTimingEstimator.estimate(text, 30_200, 30_420, 44_840, checkpoints)
        assertEquals(listOf(0, 1), estimate.anchors.map { it.wordIndex })
        val starts = estimate.words.map { it.second }
        assertEquals(31_660L, starts[0])
        assertEquals(36_100L, starts[1])
        assertTrue(starts.drop(1).all { it in 36_100L..44_840L })
        assertEquals(starts.sorted(), starts)
    }

    @Test
    fun anchorLeavesRoomForTheRemainingWords() {
        // Voiced for 8 s; a checkpoint at 7.9 s for the last two words is moved back to leave them 800 ms.
        val estimate = WordTimingEstimator.estimate(
            "one two three four five six seven eight",
            0,
            0,
            8_000,
            listOf(Checkpoint(6, 7_900)),
        )
        assertEquals(Anchor(6, 7_200, 3_740), estimate.anchors.single())
        assertTrue(estimate.words.all { it.second < 8_000 })
    }

    @Test
    fun anchorWithTooLittleTimeForTheRemainingWordsIsRejected() {
        // 20 words in 10 s; one arrives so late that 16 of them would be left for the last second.
        val text = List(20) { "words" }.joinToString(" ")
        val estimate = WordTimingEstimator.estimate(text, 0, 0, 10_000, listOf(Checkpoint(4, 9_000)))
        assertTrue(estimate.anchors.isEmpty())
        assertEquals(starts(text, 0, 0, 10_000), estimate.words.map { it.second })
    }

    @Test
    fun rejectedAnchorDoesNotHideALaterPlausibleOne() {
        // Three long words, then two short ones that arrive in the last second, as the second word does.
        val text = "comfortable comfortable comfortable so yes"
        val checkpoints = listOf(Checkpoint(1, 9_100), Checkpoint(3, 9_100))
        val estimate = WordTimingEstimator.estimate(text, 0, 0, 10_000, checkpoints)
        assertEquals(listOf(3), estimate.anchors.map { it.wordIndex })
    }

    @Test
    fun finalTextsArrivingInBurstsGiveNoCheckpoints() {
        // Gemini Nano's shape: the first text starts the clock, the rest arrive in chunks near the end.
        val progress = listOf(
            RecognitionProgress(0, 11, final = true),
            RecognitionProgress(700, 25, final = true),
            RecognitionProgress(980, 39, final = true),
        )
        assertTrue(WordTimingEstimator.checkpoints(progress, 1_000, 0, 15_000, lagMs = 0).isEmpty())
        assertNull(WordTimingEstimator.firstWordFromProgress(progress, 1_000, 0, 15_000))
    }

    @Test
    fun finalTextAmongPartialsCountsItsWordsWithoutACheckpoint() {
        val progress = listOf(
            RecognitionProgress(100, 1),
            RecognitionProgress(300, 4, final = true),
            RecognitionProgress(500, 6),
            RecognitionProgress(1_000, 9, final = true),
        )
        assertEquals(
            listOf(Checkpoint(0, 1_000), Checkpoint(4, 5_000)),
            WordTimingEstimator.checkpoints(progress, 1_000, 0, 10_000, lagMs = 0),
        )
    }

    @Test
    fun checkpointsMarkEachRiseInWordCount() {
        // 10 s of audio processed in 1 s, partials corrected by a 500 ms lag; the count drops once (revision).
        val progress = listOf(
            RecognitionProgress(0, 0),
            RecognitionProgress(100, 1),
            RecognitionProgress(200, 1),
            RecognitionProgress(300, 3),
            RecognitionProgress(350, 2),
            RecognitionProgress(500, 4),
        )
        assertEquals(
            listOf(Checkpoint(0, 10_500), Checkpoint(1, 12_500), Checkpoint(3, 14_500)),
            WordTimingEstimator.checkpoints(progress, 1_000, 10_000, 20_000, lagMs = 500),
        )
    }

    @Test
    fun tooFewPartialsGiveNoCheckpoints() {
        val progress = listOf(RecognitionProgress(0, 0), RecognitionProgress(500, 2))
        assertTrue(WordTimingEstimator.checkpoints(progress, 500, 0, 2_000, lagMs = 0).isEmpty())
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

    @Test
    fun firstWordFromProgressCoversPaddedAudio() {
        // A 2 s phrase sent with 400 ms of silence on each side: 2.8 s of audio processed in 700 ms.
        val progress = listOf(
            RecognitionProgress(0, 0),
            RecognitionProgress(350, 1),
            RecognitionProgress(700, 2),
        )
        assertEquals(11_000L, WordTimingEstimator.firstWordFromProgress(progress, 700, 10_000 - 400, 12_000 + 400))
    }
}
