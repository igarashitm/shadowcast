package io.github.igarashitm.shadowcast.benchmark

import org.junit.Assert.assertEquals
import org.junit.Test

/** chrF as sacrebleu scores it by default (#88). */
class ChrfTest {
    @Test
    fun anExactTranslationScoresAHundredAndANothingInCommonZero() {
        assertEquals(100.0, Chrf.sentence("猫が好きです。", "猫が好きです。"), 1e-9)
        assertEquals(0.0, Chrf.sentence("abc", "xyz"), 1e-9)
        assertEquals(0.0, Chrf.sentence("", "xyz"), 1e-9)
    }

    @Test
    fun recallWeighsMoreThanPrecision() {
        assertEquals(100.0 * 35 / 55, Chrf.sentence("ab", "abc"), 1e-9)
        assertEquals(true, Chrf.sentence("ab", "abc") < Chrf.sentence("abcd", "abc"))
    }

    @Test
    fun whitespaceIsIgnored() {
        assertEquals(100.0, Chrf.sentence("a piece of cake", "apiece of  cake"), 1e-9)
    }

    @Test
    fun theCorpusScoreAddsUpCountsRatherThanAveragingSentences() {
        val pairs = listOf("ab" to "abc", "xyz" to "xyz")
        val summed = Chrf.score(Chrf.stats("ab", "abc") + Chrf.stats("xyz", "xyz"))
        assertEquals(summed, Chrf.corpus(pairs), 1e-9)
        assertEquals(false, Math.abs(summed - (Chrf.sentence("ab", "abc") + 100.0) / 2) < 1e-6)
    }

    @Test
    fun japaneseIsCountedByCharacter() {
        val score = Chrf.sentence("今日は晴れ", "今日は雨")
        assertEquals(true, score > 0.0 && score < 100.0)
    }
}
