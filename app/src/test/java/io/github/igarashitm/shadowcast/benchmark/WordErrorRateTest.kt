package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.transcript.TextAnchors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WordErrorRateTest {
    @Test
    fun formattingIsNotAnError() {
        val wer = WordErrorRate.of("Hello, world! It's a well-known fact.", "hello world it’s a well known fact")
        assertEquals(0, wer.errors)
        assertEquals(7, wer.referenceWords)
        assertEquals(0.0, wer.rate!!, 0.0)
    }

    @Test
    fun countsSubstitutionsDeletionsAndInsertions() {
        val wer = WordErrorRate.of("the cat sat on the mat", "a cat sat on mat")
        assertEquals(1, wer.substitutions)
        assertEquals(1, wer.deletions)
        assertEquals(0, wer.insertions)
        assertEquals(2.0 / 6, wer.rate!!, 1e-9)

        val inserted = WordErrorRate.of("the cat sat", "the cat sat down there")
        assertEquals(WordErrorRate(0, 0, 2, 3), inserted)
    }

    @Test
    fun emptyTexts() {
        assertEquals(WordErrorRate(0, 3, 0, 3), WordErrorRate.of("one two three", ""))
        assertEquals(WordErrorRate(0, 0, 2, 0), WordErrorRate.of("", "extra words"))
        assertNull(WordErrorRate.of("", "").rate)
    }

    @Test
    fun theRateWithoutUnmatchedLeavesOutOnlyThoseInsertions() {
        val wer = WordErrorRate(substitutions = 15, deletions = 6, insertions = 190, referenceWords = 680)
        assertEquals(0.310, wer.rate!!, 0.0005)
        assertEquals(0.050, wer.rateWithout(177)!!, 0.0005)
        assertEquals(wer.rate!!, wer.rateWithout(0)!!, 0.0)
        assertNull(WordErrorRate(0, 0, 9, 0).rateWithout(9))
    }

    @Test
    fun ratesAddUp() {
        val total = WordErrorRate.ZERO + WordErrorRate(1, 0, 0, 4) + WordErrorRate(0, 1, 1, 6)
        assertEquals(WordErrorRate(1, 1, 1, 10), total)
        assertEquals(0.3, total.rate!!, 1e-9)
    }

    @Test
    fun numbersAreSpelledOutSoFormattingDoesNotCount() {
        assertEquals(
            0,
            WordErrorRate.of("I have 25 apples and 3%", "i have twenty five apples and three percent").errors,
        )
        assertEquals(0, WordErrorRate.of("about 1,200 people", "about one thousand two hundred people").errors)
        assertEquals(
            listOf("one", "hundred", "thousand", "seven"),
            WordErrorRate.normalize("100007").take(4),
        )
        assertEquals(listOf("nine", "hundred", "ninety", "nine", "thousand"), TextAnchors.spell(999_000))
        assertEquals(listOf("forty"), TextAnchors.spell(40))
        assertNull(TextAnchors.spell(1_000_000))
        assertEquals(listOf("1000000"), WordErrorRate.normalize("1000000"))
    }
}
