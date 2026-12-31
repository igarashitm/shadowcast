package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.asr.TimedToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionMatchTest {
    /** Words of [text] half a second apart, each lasting 300 ms. */
    private fun heard(text: String) =
        text.split(" ").mapIndexed { i, word -> TimedToken(word, i * 500L, i * 500L + 300) }

    /** Looks for the words in [brackets] of [transcript]; "|" marks where the recognized phrase starts and ends. */
    private fun find(transcript: String, heard: String): SelectionMatch.Result {
        val parts = transcript.split(" ")
        val words = mutableListOf<String>()
        var selected = 0..0
        var phrase = 0..Int.MAX_VALUE
        var start = 0
        var bars = 0
        for (part in parts) {
            if (part == "|") {
                phrase = if (bars++ == 0) words.size..Int.MAX_VALUE else phrase.first until words.size
                continue
            }
            if (part.startsWith("[")) start = words.size
            if (part.endsWith("]")) selected = start..words.size
            words += part.trim('[', ']')
        }
        return SelectionMatch.find(words, selected, phrase.first..minOf(phrase.last, words.lastIndex), heard(heard))
    }

    private fun assertFound(from: Int, to: Int, transcript: String, heard: String) = assertEquals(
        SelectionMatch.Result.Found(from * 500L, to * 500L + if (to == heard.count { it == ' ' }) 800 else 500),
        find(transcript, heard),
    )

    private fun assertNotFound(reason: String, transcript: String, heard: String) {
        val result = find(transcript, heard)
        assertTrue("$result", result is SelectionMatch.Result.NotFound && reason in result.reason)
    }

    @Test
    fun aWordIsFoundBetweenItsNeighbours() {
        assertFound(4, 4, "It takes a lot of [rigor,] honestly.", "takes a lot of rigor honestly")
        assertFound(0, 0, "[Rigor.]", "Rigor")
    }

    @Test
    fun theLastWordEndsSoonAfterItsSound() {
        val found = SelectionMatch.find(
            listOf("with", "rigor"),
            1..1,
            0..1,
            listOf(TimedToken("with", 0, 200), TimedToken("rigor", 300, 800), TimedToken("And", 5_000, 5_100)),
        )
        assertEquals(SelectionMatch.Result.Found(300, 1_300), found)
    }

    @Test
    fun orderAndNeighboursTellARepeatedWordApart() {
        val text = "the more you read the more you know"
        assertFound(1, 1, "The [more] you read, the more you know.", text)
        assertFound(5, 5, "The more you read, the [more] you know.", text)
        assertFound(4, 4, "[the] best part", "the music and then the best part")
        assertFound(2, 2, "[the] Kaitlin said", "the uh the Caitlin said")
    }

    @Test
    fun wordsTheTranscriptMissedDontMatter() {
        assertFound(9, 9, "we need more [rigor] here", "we need a lot of other things and more rigor here")
    }

    @Test
    fun aRepeatedWordOnlyOneEngineHeardTwiceIsUnclear() {
        assertNotFound("clear", "it was very [very] good", "it was very good")
        assertNotFound("clear", "it was [very] good", "it was very very good")
        assertNotFound("clear", "a b [the] c d", "a b the x x the c d")
    }

    @Test
    fun severalWordsAreFoundTogether() {
        assertFound(3, 5, "It was a [piece of cake,] really.", "so it was piece of cake really")
        assertFound(2, 4, "It was [piece of cake,] really.", "it was piece off cake really")
        assertNotFound("differently", "It was a [piece of cake,] really.", "it was a piece of kayak really")
    }

    @Test
    fun numbersAndPunctuationAreWrittenDifferently() {
        assertFound(2, 2, "About 25% [growth] this year", "about 25% growth this year")
        assertFound(4, 4, "About 25% [growth] this year", "About twenty five percent growth this year")
        assertFound(1, 2, "About [25] people", "about twenty five people")
        assertFound(2, 2, "a well-known [writer] today", "a well-known writer today")
    }

    @Test
    fun aNeighbourSpelledDifferentlyDoesntMatter() {
        assertFound(2, 2, "Ask Kaitlin [about] Erik today", "ask Caitlin about Eric today")
    }

    @Test
    fun theWordRecognizedDifferentlyIsNotFound() {
        assertNotFound("differently", "a lot of [rigor] honestly", "a lot of rigger honestly")
        assertNotFound("clear", "a lot of [rigor] for that and more", "a lot of rigger for that and more rigor")
        assertEquals(
            SelectionMatch.Result.NotFound("no speech recognized"),
            SelectionMatch.find(listOf("rigor"), 0..0, 0..0, emptyList()),
        )
    }

    @Test
    fun aWordAloneAmongOtherWordsIsNotTrusted() {
        assertNotFound("around it", "we need more [rigor] in our work", "la la rigor doo wop bam boom")
    }

    @Test
    fun wordsOfTheNextPhrasesTellTheEdgeApart() {
        assertFound(1, 1, "with rigor | [rigor] means care | so", "rigor rigor means care")
        assertFound(0, 0, "so this is all | [rigor] | and then we go", "rigor")
    }
}
