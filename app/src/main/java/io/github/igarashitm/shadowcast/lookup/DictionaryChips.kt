package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.dictionary.DictionaryHit
import io.github.igarashitm.shadowcast.dictionary.DictionaryLookup
import io.github.igarashitm.shadowcast.language.JapaneseWords
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.language.WordForm

/** A word or phrase of the selection the 📖 card can switch to (#87): its [text] and what to look up. */
data class DictionaryChip(
    val text: String,
    val expression: String,
    val forms: List<WordForm> = emptyList(),
    val hasEntry: Boolean = true,
)

/**
 * The chips under a multi-word lookup's 📖 card (#87), so the user can see the entry of each word
 * or phrase inside the selection without a nested lookup. In selection order: a dictionary phrase
 * inside it gets one chip in place of its words ("pick up the phone" → pick up, phone), every other
 * content word its own, function words none ([DictionaryLookup.covers]'s list). A selection an entry
 * covers as a whole (an idiom) gets none, as the card already shows it. Japanese gets a chip per
 * dictionary word, looked up in dictionary form, particles and symbols left out; that tokenizes, so
 * call it off the main thread.
 */
object DictionaryChips {
    private val SKIPPED_JA = setOf("助詞", "助動詞", "記号")

    /** Verbs that only carry another word (勉強した → 勉強), so they get no chip of their own. */
    private val LIGHT_VERBS = setOf("する", "いる", "ある", "なる", "れる", "られる", "くる", "いく")

    /**
     * The chips for [expression] in [language] ([forms] for Japanese); [find] looks a word or phrase
     * up in the dictionary the lookup uses.
     */
    suspend fun of(
        expression: String,
        language: String,
        forms: List<WordForm>,
        find: suspend (String, List<WordForm>) -> DictionaryHit?,
    ): List<DictionaryChip> {
        if (language == Languages.JAPANESE) return japanese(expression, find)
        val words = DictionaryLookup.words(expression)
        if (words.count { !DictionaryLookup.isFunctionWord(it) } < 2) return emptyList()
        if (covered(expression, language, forms, find)) return emptyList()
        val chips = mutableListOf<DictionaryChip>()
        var i = 0
        while (i < words.size) {
            val phrase = (minOf(words.size - i, words.size - 1) downTo 2).firstNotNullOfOrNull { length ->
                words.subList(i, i + length).joinToString(" ").takeIf { covered(it, language, emptyList(), find) }
                    ?.let { it to length }
            }
            if (phrase != null) {
                chips += DictionaryChip(phrase.first, phrase.first)
                i += phrase.second
                continue
            }
            val word = words[i]
            if (!DictionaryLookup.isFunctionWord(word)) {
                chips += DictionaryChip(word, word, hasEntry = find(word, emptyList()) != null)
            }
            i++
        }
        return chips.takeIf { it.size > 1 }.orEmpty()
    }

    /**
     * The chips for a word with meanings of its own that is also a form of others: itself, then its
     * base words ("saw", "see"). None when it only names the form, as its card shows them already.
     */
    fun ofBases(hit: DictionaryHit): List<DictionaryChip> {
        if (hit.bases.isEmpty() || hit.formOnly) return emptyList()
        val own = DictionaryChip(hit.entries.first().headword, hit.matched)
        return listOf(own) + hit.bases.map { DictionaryChip(it.word, it.word) }
    }

    /** The chip the card shows first: the one today's match ([matched]) is for, else the first with an entry. */
    fun default(chips: List<DictionaryChip>, matched: String, language: String): Int {
        val exact = chips.indexOfFirst {
            it.expression.equals(matched, ignoreCase = true) ||
                DictionaryLookup.covers(matched, it.expression, language, it.forms)
        }
        return exact.takeIf { it >= 0 } ?: chips.indexOfFirst { it.hasEntry }.coerceAtLeast(0)
    }

    private suspend fun covered(
        text: String,
        language: String,
        forms: List<WordForm>,
        find: suspend (String, List<WordForm>) -> DictionaryHit?,
    ): Boolean = find(text, forms)?.let { DictionaryLookup.covers(it.matched, text, language, forms) } == true

    private suspend fun japanese(
        expression: String,
        find: suspend (String, List<WordForm>) -> DictionaryHit?,
    ): List<DictionaryChip> {
        val tags = JapaneseWords.morphemes(expression).associateBy { it.start }
        val words = JapaneseWords.words(expression).filter { word ->
            val first = tags[word.start]
            first != null && first.pos !in SKIPPED_JA && first.base !in LIGHT_VERBS
        }
        if (words.size < 2) return emptyList()
        val all = words.flatMap { it.forms }
        if (covered(expression, Languages.JAPANESE, all, find)) return emptyList()
        return words.map { word ->
            DictionaryChip(
                word.text,
                word.text,
                word.forms,
                hasEntry = covered(word.text, Languages.JAPANESE, word.forms, find),
            )
        }
    }
}
