package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import org.junit.Assert.assertEquals
import org.junit.Test

/** The sentence a Japanese lookup translates (#93). */
class SelectedSentenceTest {
    private fun sentence(text: String, selected: String, within: IntRange? = null): String {
        val words = text.split(" ").mapIndexed { i, t -> TranscriptWord(i, t, i * 300L, 0) }
        val first = selected.split(" ").first()
        val start = words.indexOfFirst { it.text == first }
        val selection = start..start + selected.count { it == ' ' }
        return SelectedSentence.around(selection, words, within ?: words.indices)
            .joinToString(" ") { words[it].text }
    }

    @Test
    fun itEndsWhereTheSentencesAroundItDo() {
        val text = "It rained. The test was a piece of cake, \"really.\" Then we left."
        assertEquals("The test was a piece of cake, \"really.\"", sentence(text, "piece of cake,"))
        assertEquals("It rained.", sentence(text, "rained."))
        assertEquals("Then we left.", sentence(text, "left."))
    }

    @Test
    fun aSelectionAcrossSentencesGivesBoth() {
        assertEquals("Sleep on it. Call me.", sentence("Fine. Sleep on it. Call me. Bye.", "it. Call"))
    }

    @Test
    fun abbreviationsDontEndIt() {
        val text = "Mr. J. Smith moved to the U.S. last year."
        assertEquals(text, sentence("Hello. $text", "moved"))
    }

    @Test
    fun itStaysWithinThePassage() {
        assertEquals("two three four", sentence("one two three four five", "three", within = 1..3))
    }

    @Test
    fun textWithoutPunctuationIsCutAroundTheSelection() {
        val words = List(300) { "w$it" }
        val cut = sentence(words.joinToString(" "), "w150").split(" ")
        assertEquals(SelectedSentence.MAX_WORDS - 1, cut.size)
        assertEquals(39, cut.indexOf("w150"))
        assertEquals("w0", sentence(words.joinToString(" "), "w0").split(" ").first())
    }
}
