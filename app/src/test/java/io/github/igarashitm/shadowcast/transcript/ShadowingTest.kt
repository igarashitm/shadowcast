package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.transcript.Shadowing.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class ShadowingTest {
    private fun phrase(i: Int, start: Long, end: Long, words: Boolean = true) =
        TranscriptSegment(i, start, end, if (words) listOf(TranscriptWord(i, "w$i", start, i)) else emptyList())

    private val phrases = listOf(phrase(0, 0, 2_000), phrase(1, 2_500, 3_000), phrase(2, 4_000, 8_000))
    private var settings = Shadowing.Settings()
    private val tracker = Shadowing.Tracker { settings }

    private fun ticks(vararg positions: Long, ads: List<AdSpan> = emptyList(), looping: Boolean = false) =
        positions.map { tracker.tick(phrases, ads, looping, it) }

    @Test
    fun gapsFollowThePhrasesLengthWithAFloorOrAreFixed() {
        assertEquals(2_000L, Shadowing.gapMs(phrases[0], Shadowing.Gap.SAME))
        assertEquals(1_500L, Shadowing.gapMs(phrases[0], Shadowing.Gap.SHORTER))
        assertEquals(6_000L, Shadowing.gapMs(phrases[2], Shadowing.Gap.LONGER))
        assertEquals("a short phrase still gets a second", 1_000L, Shadowing.gapMs(phrases[1], Shadowing.Gap.SHORTER))
        assertEquals(3_000L, Shadowing.gapMs(phrases[1], Shadowing.Gap.FIXED_3S))
        assertEquals(5_000L, Shadowing.gapMs(phrases[2], Shadowing.Gap.FIXED_5S))
    }

    @Test
    fun eachPhraseEndPausesOnce() {
        assertEquals(
            listOf(
                Step.Continue,
                Step.Pause(2_000),
                Step.Continue,
                Step.Continue,
                Step.Pause(1_000),
                Step.Continue,
                Step.Pause(4_000),
            ),
            ticks(1_000, 2_010, 2_060, 2_600, 3_020, 5_000, 8_030),
        )
    }

    @Test
    fun aSeekOverPhrasesDoesntPauseAndAResetStartsFromThere() {
        assertEquals(listOf(Step.Continue), ticks(5_000))
        tracker.reset(phrases, 2_200)
        assertEquals(listOf(Step.Pause(1_000)), ticks(3_050))
        tracker.reset(phrases, 0)
        assertEquals("seeking back plays the earlier phrases with gaps again", listOf(Step.Pause(2_000)), ticks(2_020))
    }

    @Test
    fun theLoopTakesPrecedence() {
        assertEquals(listOf(Step.Continue, Step.Continue), ticks(2_010, 3_010, looping = true))
        assertEquals("the next phrase after the loop ends pauses again", listOf(Step.Pause(4_000)), ticks(8_010))
    }

    @Test
    fun twiceReplaysThePhraseThenPauses() {
        settings = Shadowing.Settings(twice = true)
        assertEquals(listOf(Step.Replay(0)), ticks(2_010))
        assertEquals("the replay plays without a gap", listOf(Step.Continue), ticks(500))
        assertEquals(listOf(Step.Pause(2_000)), ticks(2_010))
        assertEquals(listOf(Step.Replay(2_500), Step.Continue, Step.Pause(1_000)), ticks(3_010, 2_600, 3_010))
    }

    @Test
    fun noGapNextToAnAdOrForPhrasesWithoutSpeech() {
        val ad = AdSpan(3_100, 3_900)
        assertEquals("the phrase before the ad plays on into it", listOf(Step.Continue), ticks(3_010, ads = listOf(ad)))
        assertEquals("the first phrase after it pauses", listOf(Step.Pause(4_000)), ticks(8_010, ads = listOf(ad)))
        tracker.reset(phrases, 0)
        assertEquals("a phrase inside an ad", listOf(Step.Continue), ticks(2_010, ads = listOf(AdSpan(0, 2_100))))
        val silent = listOf(phrase(0, 0, 2_000, words = false))
        assertEquals(Step.Continue, Shadowing.Tracker { settings }.tick(silent, emptyList(), false, 2_010))
    }

    @Test
    fun theLastPhrasePausesAndANewEpisodeStartsAfresh() {
        tracker.reset(phrases, 7_000)
        assertEquals(listOf(Step.Pause(4_000)), ticks(8_010))
        val next = listOf(phrase(0, 500, 1_500))
        tracker.reset(next, 0)
        assertEquals(Step.Pause(1_000), tracker.tick(next, emptyList(), false, 1_510))
    }
}
