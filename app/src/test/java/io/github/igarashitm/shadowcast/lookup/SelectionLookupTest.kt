package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import io.github.igarashitm.shadowcast.transcript.WordTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SelectionLookupTest {
    private val phrases = listOf("Welcome back.", "It was a piece of cake, really.", "Next up, idioms.", "Bye now.")
    private val segments = phrases.mapIndexed { i, text -> i to text.split(" ") }.let { split ->
        var next = 0
        split.map { (i, texts) ->
            val start = i * 5_000L
            TranscriptSegment(
                i,
                start,
                start + 4_000,
                texts.mapIndexed { w, t -> TranscriptWord(next++, t, start + w * 500, i) },
            )
        }
    }
    private val words = segments.flatMap { it.words }
    private val episode = "Idioms you can use today" to "<p>Easy idioms</p>"

    private fun indexOf(text: String) = words.indexOfFirst { it.text == text }

    private fun request(
        selection: IntRange,
        times: WordTimes? = WordTimes.MEASURED,
        episode: Pair<String, String?>? = this.episode,
    ) = SelectionLookup.request(selection, words, segments, episode, "en", LookupLanguage.JAPANESE, times)

    @Test
    fun theExpressionIsTheSelectedWordsWithoutTheirPunctuation() {
        val request = request(indexOf("piece")..indexOf("cake,"))
        assertEquals("piece of cake", request.expression)
        assertEquals(3, request.wordCount)
        assertEquals(LookupLanguage.ENGLISH, request.source)
        assertEquals(LookupLanguage.JAPANESE, request.answer)
    }

    @Test
    fun theContextIsThePhraseWithOneOnEachSide() {
        assertEquals(
            "Welcome back. It was a piece of cake, really. Next up, idioms.",
            request(indexOf("piece")..indexOf("cake,")).context,
        )
        assertEquals("at the start", "Welcome back. It was a piece of cake, really.", request(0..0).context)
        assertEquals("at the end", "Next up, idioms. Bye now.", request(words.lastIndex..words.lastIndex).context)
    }

    @Test
    fun theEpisodeSaysWhatItIsAbout() {
        assertEquals("Idioms you can use today: Easy idioms", request(0..0).about)
        assertEquals(
            "only what fits",
            SelectionLookup.ABOUT_CHARS,
            request(0..0, episode = "" to "x".repeat(1_000)).about?.length,
        )
        assertNull(request(0..0, episode = null).about)
    }

    @Test
    fun onlyATimedTranscriptHasAClip() {
        assertNotNull(request(indexOf("piece")..indexOf("cake,")).clip)
        assertNull(request(indexOf("piece")..indexOf("cake,"), times = null).clip)
        assertNull("measured: nothing to look for", request(indexOf("piece")..indexOf("cake,")).search)
        val estimated = request(indexOf("cake,")..indexOf("cake,"), WordTimes.ESTIMATED)
        assertEquals("the 4 s phrase", 5_000L..9_000L, estimated.clip)
        assertEquals("cake,", estimated.search?.let { it.words[it.selected.first] })
    }

    @Test
    fun unspacedLanguagesJoinWithoutSpaces() {
        val ja = listOf("朝飯", "前", "だ。").mapIndexed { i, t -> TranscriptWord(i, t, i * 300L, 0) }
        val request = SelectionLookup.request(
            0..1,
            ja,
            listOf(TranscriptSegment(0, 0, 2_000, ja)),
            null,
            "ja",
            LookupLanguage.ENGLISH,
            times = WordTimes.MEASURED,
        )
        assertEquals("朝飯前", request.expression)
        assertEquals("朝飯前だ。", request.context)
        assertEquals(LookupLanguage.JAPANESE, request.source)
    }

    /** The sentences around the selected one, which needn't be the phrases of the context. */
    @Test
    fun thePassageIsTheSentenceWithOneOnEachSide() {
        assertEquals(
            "It was a piece of cake, really. Next up, idioms. Bye now.",
            request(indexOf("idioms.")..indexOf("idioms.")).passage,
        )
    }
}
