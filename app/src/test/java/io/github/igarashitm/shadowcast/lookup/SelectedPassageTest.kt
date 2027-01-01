package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import org.junit.Assert.assertEquals
import org.junit.Test

/** The passage LFM explains an expression in (#93). */
class SelectedPassageTest {
    private fun passage(text: String, selected: String): String {
        val words = text.split(" ").mapIndexed { i, t -> TranscriptWord(i, t, i * 300L, 0) }
        val start = words.indexOfFirst { it.text == selected.split(" ").first() }
        return SelectedPassage.around(start..start + selected.count { it == ' ' }, words)
            .joinToString(" ") { words[it].text }
    }

    @Test
    fun itIsTheSentenceWithOneOnEachSide() {
        val text = "We met. It rained. The test was a piece of cake, \"really.\" Then we left. Bye."
        assertEquals(
            "It rained. The test was a piece of cake, \"really.\" Then we left.",
            passage(text, "piece of cake,"),
        )
        assertEquals("We met. It rained.", passage(text, "We"))
        assertEquals("Then we left. Bye.", passage(text, "Bye."))
    }

    @Test
    fun abbreviationsDontEndASentence() {
        val text = "Hello. Mr. J. Smith moved to the U.S. last year. Bye."
        assertEquals(text, passage(text, "moved"))
    }

    @Test
    fun aNeighbourThatMakesItTooLongIsLeftOut() {
        val long = List(SelectedPassage.MAX_WORDS) { "w$it" }.joinToString(" ") + "."
        assertEquals("Look at it. Right.", passage("$long Look at it. Right.", "Look"))
        assertEquals("Right. Look at it.", passage("Right. Look at it. $long", "Look"))
    }

    @Test
    fun textWithoutPunctuationIsCutAroundTheSelection() {
        val text = List(300) { "w$it" }.joinToString(" ")
        val cut = passage(text, "w150").split(" ")
        assertEquals(SelectedPassage.MAX_WORDS - 1, cut.size)
        assertEquals(39, cut.indexOf("w150"))
        assertEquals("w0", passage(text, "w0").split(" ").first())
    }
}
