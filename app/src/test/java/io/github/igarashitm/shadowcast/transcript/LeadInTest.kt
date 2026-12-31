package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeadInTest {
    private fun tokens(text: String) = WordTimingEstimator.tokenize(text)

    private fun strip(recognized: String, known: String) = LeadInOverlap.strip(tokens(recognized), tokens(known))

    @Test
    fun exactRepeatOfTheKnownTailIsDropped() {
        val overlap = strip("and I love it. Like, I have to say this", "Out of control, and I love it.")

        assertEquals(OverlapMatch.MATCHED, overlap.match)
        assertEquals(tokens("and I love it."), overlap.dropped)
        assertEquals(tokens("Like, I have to say this"), overlap.kept)
    }

    @Test
    fun recognitionVarianceStillAligns() {
        val overlap = strip("going to be fine tomorrow, I think we should", "it's gonna be fine tomorrow")

        assertEquals(OverlapMatch.MATCHED, overlap.match)
        assertEquals(tokens("I think we should"), overlap.kept)
    }

    @Test
    fun aDroppedOrMisheardKnownWordIsTolerated() {
        val overlap = strip("we went to markets yesterday so let's go", "and then we went to the market yesterday")

        assertEquals(OverlapMatch.MATCHED, overlap.match)
        assertEquals(tokens("so let's go"), overlap.kept)
    }

    @Test
    fun aGarbledWordCutByTheLeadInStartIsDropped() {
        val overlap = strip("ing about the weather and then we left", "we were talking about the weather")

        assertEquals(OverlapMatch.MATCHED, overlap.match)
        assertEquals(tokens("and then we left"), overlap.kept)
    }

    @Test
    fun aSingleWordAtTheSeamIsDropped() {
        val overlap = strip("Right. So the next thing", "that is all right.")

        assertEquals(OverlapMatch.MATCHED, overlap.match)
        assertEquals(tokens("So the next thing"), overlap.kept)
    }

    @Test
    fun nothingKnownKeepsEverything() {
        val overlap = strip("Let's go!", "")

        assertEquals(OverlapMatch.NOTHING_KNOWN, overlap.match)
        assertEquals(tokens("Let's go!"), overlap.kept)
    }

    @Test
    fun noOverlapKeepsEverything() {
        val overlap = strip("completely different words here", "nothing in common at all")

        assertEquals(OverlapMatch.NOT_FOUND, overlap.match)
        assertEquals(4, overlap.kept.size)
        assertEquals(emptyList<String>(), overlap.dropped)
    }

    @Test
    fun aSingleCommonWordAwayFromTheSeamIsUncertain() {
        val overlap = strip("the show starts now", "we talked to the guests for an hour")

        assertEquals(OverlapMatch.UNCERTAIN, overlap.match)
        assertEquals(tokens("the show starts now"), overlap.kept)
    }

    @Test
    fun scatteredMatchesAreUncertain() {
        val overlap = strip("so a b c d I e f g h it", "so I it")

        assertEquals(OverlapMatch.UNCERTAIN, overlap.match)
        assertEquals(11, overlap.kept.size)
    }

    @Test
    fun recognizingOnlyTheLeadInKeepsNothing() {
        val overlap = strip("love it.", "and I love it.")

        assertEquals(OverlapMatch.MATCHED, overlap.match)
        assertEquals(emptyList<String>(), overlap.kept)
    }

    @Test
    fun progressCountsLoseTheDroppedWords() {
        val progress = listOf(RecognitionProgress(100, 1), RecognitionProgress(200, 3), RecognitionProgress(300, 5))

        assertEquals(progress, LeadInOverlap.withoutDropped(progress, 0))
        assertEquals(
            listOf(0, 0, 2),
            LeadInOverlap.withoutDropped(progress, 3).map { it.wordCount },
        )
    }

    @Test
    fun leadInKeepsOnlyTheLatestAudioAndWords() {
        val first = LeadIn.start(
            ShortArray(16_000) {
                1
            },
            endMs = 1_000,
            text = "one two three",
            maxMs = 1_500,
            maxTokens = 4,
        )
        val second = first.extend(
            ShortArray(16_000) {
                2
            },
            endMs = 2_000,
            text = "four five",
            maxMs = 1_500,
            maxTokens = 4,
        )

        assertEquals(1_500, second.durationMs)
        assertEquals(1.toShort(), second.samples.first())
        assertEquals(2.toShort(), second.samples.last())
        assertEquals(2_000, second.endMs)
        assertEquals(tokens("two three four five"), second.tokens)
    }

    @Test
    fun leadInStartsOverAfterAGap() {
        val first = LeadIn.start(ShortArray(16_000) { 1 }, endMs = 1_000, text = "one", maxMs = 3_000, maxTokens = 10)
        val adjacent = LeadIn.after(first, ShortArray(8_000) { 2 }, 1_000, 1_500, "two", 3_000, 10)
        val apart = LeadIn.after(first, ShortArray(8_000) { 2 }, 1_200, 1_700, "two", 3_000, 10)
        val fresh = LeadIn.after(null, ShortArray(8_000) { 2 }, 1_200, 1_700, "two", 3_000, 10)

        assertEquals(tokens("one two"), adjacent.tokens)
        assertEquals(1_500, adjacent.durationMs)
        assertEquals(tokens("two"), apart.tokens)
        assertArrayEquals(ShortArray(8_000) { 2 }, apart.samples)
        assertEquals(tokens("two"), fresh.tokens)
    }

    private fun progress(vararg points: Pair<Long, Int>) = points.map { (at, count) -> RecognitionProgress(at, count) }

    @Test
    fun timingDropsLeadInWordsTheTextNeverSaw() {
        val overlap = LeadInOverlap.strip(
            tokens("Play shop is easier. Valley of Apple devices"),
            emptyList(),
            timed = 4,
        )

        assertEquals(OverlapMatch.NOTHING_KNOWN, overlap.match)
        assertEquals(tokens("Play shop is easier."), overlap.dropped)
        assertEquals(tokens("Valley of Apple devices"), overlap.kept)
        assertTrue(overlap.disagree)
    }

    @Test
    fun withAMatchTheLargerCutWins() {
        val recognized = tokens("and I love it. Like, I have to say this")
        val known = tokens("Out of control, and I love it.")

        val moreByTiming = LeadInOverlap.strip(recognized, known, timed = 5)
        assertEquals(tokens("I have to say this"), moreByTiming.kept)
        assertEquals(4, moreByTiming.textDropped)
        assertTrue(moreByTiming.disagree)

        val lessByTiming = LeadInOverlap.strip(recognized, known, timed = 2)
        assertEquals(tokens("Like, I have to say this"), lessByTiming.kept)

        val agreeing = LeadInOverlap.strip(recognized, known, timed = 4)
        assertFalse(agreeing.disagree)
    }

    @Test
    fun withoutTimingTheTextDecidesAsBefore() {
        val overlap = LeadInOverlap.strip(
            tokens("the show starts now"),
            tokens("we talked to the guests"),
            timed = null,
        )

        assertEquals(OverlapMatch.UNCERTAIN, overlap.match)
        assertEquals(4, overlap.kept.size)
        assertFalse(overlap.disagree)
        assertFalse(LeadInOverlap.strip(tokens("the show"), tokens("x"), timed = 0).disagree)
    }

    @Test
    fun wordsBeforeTheBoundaryCountWithAMargin() {
        val points = progress(1_300L to 1, 2_300L to 3, 3_300L to 5, 4_300L to 7)

        assertEquals(3, LeadInTiming.wordsBefore(points, 5_000, 0, 5_000, boundaryMs = 2_000, lagMs = 1_200))
        assertEquals(1, LeadInTiming.wordsBefore(points, 5_000, 0, 5_000, boundaryMs = 1_200, lagMs = 1_200))
        assertEquals(7, LeadInTiming.wordsBefore(points, 5_000, 0, 5_000, boundaryMs = 9_000, lagMs = 1_200))
        assertEquals(null, LeadInTiming.wordsBefore(points.take(2), 5_000, 0, 5_000, 2_000, 1_200))
    }

    @Test
    fun finalTextsAloneDontTimeTheLeadIn() {
        val points = progress(0L to 8, 600L to 15, 900L to 22).map { it.copy(final = true) }

        assertEquals(null, LeadInTiming.wordsBefore(points, 1_000, 0, 9_000, boundaryMs = 3_000, lagMs = 0))
        assertEquals(null, LeadInTiming.lastWordStart(points, 1_000, 0, 9_000, lagMs = 0))
    }

    @Test
    fun wordsOnlyAFinalTextAddedAreNotCountedInTheLeadIn() {
        val points = progress(500L to 1, 1_000L to 3)
        val atTheEnd = points + RecognitionProgress(5_000, 8, final = true)
        val inTheMiddle = points + RecognitionProgress(2_500, 5, final = true) + RecognitionProgress(4_000, 6)

        assertEquals(3, LeadInTiming.wordsBefore(atTheEnd, 5_000, 0, 5_000, boundaryMs = 2_000, lagMs = 0))
        assertEquals(3, LeadInTiming.wordsBefore(inTheMiddle, 5_000, 0, 5_000, boundaryMs = 2_000, lagMs = 0))
    }

    @Test
    fun lastWordStartIsTheLastRise() {
        val points = progress(1_300L to 1, 1_800L to 3, 2_400L to 5, 3_000L to 5)

        assertEquals(1_200L, LeadInTiming.lastWordStart(points, 4_000, 0, 4_000, lagMs = 1_200))
        assertEquals(null, LeadInTiming.lastWordStart(emptyList(), 4_000, 0, 4_000, 1_200))
    }
}
