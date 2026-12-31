package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.language.Sentences
import io.github.igarashitm.shadowcast.transcript.TranscriptWord

/**
 * The sentence around words selected in the transcript, for translating it (#93). Phrases don't
 * end where sentences do, so it's looked for in the words. Text without punctuation gives at most
 * [MAX_WORDS] words around the selection, which the model can take and a card can show.
 */
object SelectedSentence {
    const val MAX_WORDS = 80

    /** The indexes in [words] of the sentences [selection] is in, looking no further than [within]. */
    fun around(selection: IntRange, words: List<TranscriptWord>, within: IntRange): IntRange {
        var first = selection.first
        while (first > within.first && !ends(words[first - 1].text)) first--
        var last = selection.last
        while (last < within.last && !ends(words[last].text)) last++
        val spare = MAX_WORDS - selection.count()
        if (last - first < MAX_WORDS) return first..last
        return maxOf(
            first,
            selection.first - spare.coerceAtLeast(0) / 2,
        )..minOf(last, selection.last + spare.coerceAtLeast(0) / 2)
    }

    private fun ends(word: String): Boolean = Sentences.ends(word) && !abbreviated(word)

    /** "Mr.", "e.g.", "J." and "U.S." end in a period without ending the sentence, more often than not. */
    private fun abbreviated(word: String): Boolean {
        val bare = word.trim('"', '“', '”', '(', ')', '\'')
        return bare.lowercase() in ABBREVIATIONS || INITIALS.matches(bare)
    }

    private val ABBREVIATIONS = setOf("mr.", "mrs.", "ms.", "dr.", "prof.", "st.", "vs.", "jr.", "sr.", "e.g.", "i.e.")
    private val INITIALS = Regex("([A-Z]\\.)+")
}
