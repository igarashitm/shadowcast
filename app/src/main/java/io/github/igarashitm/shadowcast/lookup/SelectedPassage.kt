package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.language.Sentences
import io.github.igarashitm.shadowcast.transcript.TranscriptWord

/**
 * The passage around words selected in the transcript that LFM explains them in (#93): their
 * sentence with the one before and the one after. Phrases don't end where sentences do, so they're
 * looked for in the words. It has at most [MAX_WORDS] words, as each one adds to the wait: a
 * neighbour that doesn't fit is left out, and text without punctuation is cut around the selection.
 */
object SelectedPassage {
    const val MAX_WORDS = 80

    /** The indexes in [words] of the passage around [selection]. */
    fun around(selection: IntRange, words: List<TranscriptWord>): IntRange {
        val first = startOf(selection.first, words)
        val last = endOf(selection.last, words)
        if (last - first >= MAX_WORDS) {
            val spare = (MAX_WORDS - selection.count()).coerceAtLeast(0) / 2
            return maxOf(first, selection.first - spare)..minOf(last, selection.last + spare)
        }
        val before = if (first > 0) startOf(first - 1, words) else first
        val from = if (last - before < MAX_WORDS) before else first
        val after = if (last < words.lastIndex) endOf(last + 1, words) else last
        return from..(if (after - from < MAX_WORDS) after else last)
    }

    /** The first word of the sentence that word [at] is in; looks no further than a passage is long. */
    private fun startOf(at: Int, words: List<TranscriptWord>): Int {
        var first = at
        while (first > 0 && at - first < MAX_WORDS && !ends(words[first - 1].text)) first--
        return first
    }

    private fun endOf(at: Int, words: List<TranscriptWord>): Int {
        var last = at
        while (last < words.lastIndex && last - at < MAX_WORDS && !ends(words[last].text)) last++
        return last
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
