package io.github.igarashitm.shadowcast.language

import io.github.igarashitm.shadowcast.asr.TimedToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseWordsTest {
    @Test
    fun morphemesBecomeLearnerWords() {
        assertEquals(listOf("昨日", "は", "寿司", "を", "食べました。"), JapaneseWords.split("昨日は寿司を食べました。"))
        val eat = JapaneseWords.words("食べました").single()
        assertEquals("食べる", eat.base)
        assertEquals("タベマシタ", eat.reading)
        assertEquals(listOf("食べ", "まし", "た"), eat.forms.map { it.surface })
    }

    @Test
    fun mixedScriptsAndNumbers() {
        val words = JapaneseWords.split("今日はPodcastを3回、聞きます！")
        assertTrue(words.toString(), words.contains("Podcast"))
        assertTrue(words.toString(), words.any { it.startsWith("3") })
        assertTrue(words.toString(), words.any { it.startsWith("聞き") && it.endsWith("！") })
        assertEquals("今日はPodcastを3回、聞きます！", words.joinToString(""))
    }

    @Test
    fun punctuationAndBracketsFollowKinsoku() {
        val text = "彼は「本当に？」と言った。そして、『また明日』（たぶん）と書いた…"
        val words = JapaneseWords.words(text)
        assertEquals(text, words.joinToString("") { it.text })
        val noLineStart = "、。，．？！」』）…".toSet()
        val noLineEnd = "「『（".toSet()
        for (word in words) {
            assertTrue("starts with closing punctuation: ${word.text}", word.text.first() !in noLineStart)
            assertTrue("ends with an opening bracket: ${word.text}", word.text.last() !in noLineEnd)
        }
        for (word in words) assertEquals(word.text, text.substring(word.start, word.end))
    }

    @Test
    fun spacesAreDroppedAndBlankIsEmpty() {
        assertEquals(listOf("はい", "そう", "です"), JapaneseWords.split("はい そう です"))
        assertTrue(JapaneseWords.words("  ").isEmpty())
    }

    @Test
    fun characterTimesBecomeWordTimes() {
        val chars = "寿司を食べた".mapIndexed { i, c -> TimedToken(c.toString(), 1_000L + i * 200, 1_000L + i * 200 + 150) }
        val words = JapaneseWords.timed(chars)
        assertEquals(listOf("寿司", "を", "食べた"), words.map { it.text })
        assertEquals(listOf(1_000L to 1_350L, 1_400L to 1_550L, 1_600L to 2_150L), words.map { it.startMs to it.endMs })
        val pieces = listOf(TimedToken("寿", 0, 100), TimedToken("司を食", 100, 400), TimedToken("べた", 400, 600))
        assertEquals(
            listOf(0L to 400L, 100L to 400L, 100L to 600L),
            JapaneseWords.timed(pieces).map {
                it.startMs to
                    it.endMs
            },
        )
        assertTrue(JapaneseWords.timed(emptyList()).isEmpty())
    }

    @Test
    fun lookupAnswersSelectTheSameWordsWithoutPunctuation() {
        val text = "「行動」は大切です。"
        val ranges = JapaneseWords.ranges(text)
        assertEquals(listOf("行動", "は", "大切", "です"), ranges.map { text.substring(it) })
    }

    @Test
    fun wordsAreSplitAndJoinedPerLanguage() {
        assertEquals(listOf("寿司", "を", "食べた"), Words.split("寿司を食べた", "ja"))
        assertEquals("寿司 を 食べた", Words.spaced("寿司を食べた", "ja"))
        assertEquals("寿司を食べた", Words.join(listOf("寿司", "を", "食べた"), "ja"))
        assertEquals(listOf("get", "the", "hang"), Words.split(" get  the hang ", "en"))
        assertEquals(" ", Words.separator("en"))
        assertEquals("", Words.separator("ja"))
    }

    @Test
    fun sentencesEndOutsideQuotes() {
        var depth = 0
        val ends = listOf("彼は", "「本当に。", "嘘。」", "と言った。", "Really?", "Yes.\"").map { word ->
            depth = Sentences.depthAfter(depth, word)
            Sentences.ends(word, depth)
        }
        assertEquals(listOf(false, false, true, true, true, true), ends)
        assertEquals(0, Sentences.depthAfter(0, "」」"))
    }
}
