package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.language.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseAlignmentTest {
    private val script = "今日は東京の天気について話します。とても暑い一日でした。彼は「本当に暑いね。もう夏だ。」と言いました。" +
        "明日は雨が降るそうなので、傘を持って出かけましょう。週末は晴れるといいですね。それでは、また来週お会いしましょう。"

    /** What a recognizer heard: the same speech with a few errors, as spaced words, a phrase per chunk. */
    private fun recognized(): List<TranscriptSegment> {
        val heard = listOf(
            "今日は東京の天気について話します",
            "とても熱い一日でした",
            "彼は本当に暑いねもう夏だと言いました",
            "明日は雨が降るそうなので傘を持って出かけましょう",
            "週末は晴れるといいですね",
            "それではまた来週お会いしましょう",
        )
        var index = 0
        return heard.mapIndexed { s, text ->
            val words = Words.split(text, "ja").mapIndexed { i, w ->
                TranscriptWord(index++, w, s * 5_000L + i * 300, s)
            }
            TranscriptSegment(s, s * 5_000L, s * 5_000L + 4_500, words)
        }
    }

    @Test
    fun anUntimedJapaneseTranscriptIsTimedByCharacters() {
        val result = UntimedAlignment.align(listOf(TranscriptParagraph("宮川", script)), recognized(), "ja")
        assertTrue("$result", result is UntimedAlignment.Result.Timed)
        val timed = result as UntimedAlignment.Result.Timed
        assertTrue("matched ${timed.matchedShare}", timed.matchedShare > 0.8)
        val sentences = timed.segments.map { s -> s.words.joinToString("") { it.text } }
        assertEquals("今日は東京の天気について話します。とても暑い一日でした。", sentences[0])
        assertTrue(sentences.toString(), sentences.any { it.startsWith("彼は「本当に暑いね。もう夏だ。」と言いました。") })
        assertEquals(script, sentences.joinToString(""))
        assertTrue(timed.segments.all { it.speaker == "宮川" })
        val starts = timed.segments.map { it.startMs }
        assertEquals(starts.sorted(), starts)
        val umbrella = timed.segments.first { it.words.first().text == "明日" }
        assertTrue("the umbrella sentence is timed near its phrase: $starts", umbrella.startMs in 14_000L..16_000L)
    }

    @Test
    fun englishStillAlignsByWords() {
        val words = "the quick brown fox jumps over the lazy dog and then runs far away into the deep dark forest"
        val heard = words.split(" ").mapIndexed { i, w -> TranscriptWord(i, w, i * 400L, 0) }
        val recognized = listOf(TranscriptSegment(0, 0, 9_000, heard))
        val paragraph = TranscriptParagraph(null, words.replaceFirstChar { it.uppercase() } + ".")
        val result = UntimedAlignment.align(listOf(paragraph), recognized)
        assertTrue(result is UntimedAlignment.Result.Timed)
    }

    @Test
    fun japaneseCuesBecomeWords() {
        val cues = listOf(Cue(0, 3_000, "今日は東京の天気です。"), Cue(3_000, 6_000, "暑いですね。"))
        val segments = PublisherTranscript.toSegments(PublisherTranscript.Format.VTT, cues, "ja")
        assertEquals(listOf("今日", "は", "東京", "の", "天気", "です。"), segments[0].words.map { it.text })
        assertTrue(segments[0].words.zipWithNext().all { (a, b) -> a.startMs <= b.startMs })
        val english = PublisherTranscript.toSegments(PublisherTranscript.Format.VTT, cues.take(1))
        assertEquals(listOf("今日は東京の天気です。"), english.single().words.map { it.text })
    }
}
