package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.language.JapaneseWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseTranscriptCorrectorTest {
    private fun segments(vararg texts: String) = texts.mapIndexed { s, text ->
        TranscriptSegment(
            s,
            s * 5_000L,
            s * 5_000L + 4_000,
            JapaneseWords.split(text).mapIndexed { i, w ->
                TranscriptWord(s * 100 + i, w, s * 5_000L + i * 200, s)
            },
        )
    }

    private fun text(segments: List<TranscriptSegment>) = segments.joinToString("/") { s ->
        s.words.joinToString("") { it.text }
    }

    private val publisher = listOf(
        TranscriptParagraph(null, "今日のゲストは宮川大介さんです。よろしくお願いします。"),
        TranscriptParagraph(null, "宮川さんは東京で働いています。"),
    )

    @Test
    fun homophonesAreWrittenAsThePublisherDoes() {
        val heard = segments("今日のゲストは宮側大介さんです。", "よろしくお願いします。", "みやがわさんは東京で働いています。")
        val (fixed, changes) = JapaneseTranscriptCorrector.correct(heard, publisher)
        assertEquals(
            "different lengths (みやがわ, 宮川) aren't paired one for one, so only 宮側 changes",
            "今日のゲストは宮川大介さんです。/よろしくお願いします。/みやがわさんは東京で働いています。",
            text(fixed),
        )
        assertEquals(listOf(TranscriptCorrector.Change("側", "川")), changes)
        assertEquals(heard.map { it.words.size }, fixed.map { it.words.size })
        assertEquals(
            heard.flatMap { s ->
                s.words.map { it.startMs }
            },
            fixed.flatMap { s -> s.words.map { it.startMs } },
        )
    }

    @Test
    fun differentWordsDigitsAndLongGapsAreLeftAlone() {
        val heard = segments("今日のゲストは中村大介さんです。よろしくお願いします。", "宮川さんは東京で12年働いています。")
        val (fixed, changes) = JapaneseTranscriptCorrector.correct(heard, publisher)
        assertEquals(text(heard), text(fixed))
        assertTrue(changes.toString(), changes.isEmpty())
    }
}
