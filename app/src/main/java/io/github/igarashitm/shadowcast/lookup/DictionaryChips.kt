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
 * content word its own, function words none ([DictionaryLookup.covers]'s list and [NO_CHIP]). A
 * selection an entry covers as a whole (an idiom) gets none, as the card already shows it. The card
 * starts with the entry of the chip [first] names, so the two always agree. Japanese gets a chip per
 * dictionary word, looked up in dictionary form, particles and symbols left out; that tokenizes, so
 * call it off the main thread.
 */
object DictionaryChips {
    private val SKIPPED_JA = setOf("助詞", "助動詞", "記号")

    /**
     * Prepositions, particles, conjunctions, pronouns and forms of "be": no chip of their own, as a
     * learner rarely needs their entry, but part of phrases ("piece of cake", "pick up"). Apart from
     * [DictionaryLookup.isFunctionWord]'s list, which decides what an idiom's entry may leave out.
     */
    private val NO_CHIP = setOf(
        "of", "in", "on", "at", "by", "for", "from", "with", "into", "as", "than", "up", "down", "out", "off",
        "and", "or", "but", "if", "so", "that", "this", "these", "those", "which", "who", "what",
        "i", "he", "she", "we", "they", "it's", "that's", "am", "is", "are", "was", "were", "be",
    )

    /** Verbs that only carry another word (勉強した → 勉強), so they get no chip of their own. */
    private val LIGHT_VERBS = setOf("する", "いる", "ある", "なる", "れる", "られる", "くる", "いく")

    /**
     * The chips for [expression] in [language] ([forms] for Japanese); [find] looks a word or phrase
     * up in the dictionary the lookup uses. A single one has nothing to switch to, so it isn't shown,
     * but it is still the part of the selection to look up ("harbor" in "of the harbor").
     */
    suspend fun of(
        expression: String,
        language: String,
        forms: List<WordForm>,
        find: suspend (String, List<WordForm>) -> DictionaryHit?,
    ): List<DictionaryChip> {
        if (language == Languages.JAPANESE) return japanese(expression, find)
        val words = DictionaryLookup.words(expression)
        if (words.size < 2) return emptyList()
        if (covered(expression, language, forms, find)) return emptyList()
        val chips = mutableListOf<DictionaryChip>()
        var i = 0
        while (i < words.size) {
            val phrase = (minOf(words.size - i, words.size - 1) downTo 2).firstNotNullOfOrNull { length ->
                phrase(words.subList(i, i + length), find)?.let { it to length }
            }
            if (phrase != null) {
                // "in that" is an entry, but no more worth a chip than its words.
                if (DictionaryLookup.words(phrase.first).any(::isContentWord)) {
                    chips += DictionaryChip(phrase.first, phrase.first)
                }
                i += phrase.second
                continue
            }
            val word = words[i]
            if (isContentWord(word)) {
                chips += DictionaryChip(word, word, hasEntry = find(word, emptyList()) != null)
            }
            i++
        }
        return chips
    }

    /**
     * [words] as a dictionary phrase, or null when no entry covers them. Function words around it
     * that the entry leaves out are left out too ("pick up the" → "pick up").
     */
    private suspend fun phrase(
        words: List<String>,
        find: suspend (String, List<WordForm>) -> DictionaryHit?,
    ): String? {
        val text = words.joinToString(" ")
        val hit = find(text, emptyList()) ?: return null
        if (!DictionaryLookup.covers(hit.matched, text, Languages.ENGLISH)) return null
        if (words.size == 2 || DictionaryLookup.words(hit.matched).size >= words.size) return text
        val shorter = when {
            DictionaryLookup.isFunctionWord(words.last()) -> words.dropLast(1)
            DictionaryLookup.isFunctionWord(words.first()) -> words.drop(1)
            else -> return text
        }
        return phrase(shorter, find) ?: text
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

    /**
     * The chip whose entry the card shows first: a phrase, as a learner selecting around "pick up"
     * wants it rather than its first word, else the first one with an entry. Null when none has one.
     */
    fun first(chips: List<DictionaryChip>): Int? {
        val phrase = chips.indexOfFirst { it.hasEntry && isPhrase(it.expression) }
        return (if (phrase >= 0) phrase else chips.indexOfFirst { it.hasEntry }).takeIf { it >= 0 }
    }

    /**
     * Two words or more that say something together: "pick up", not "the universe", which is one word
     * with its article.
     */
    private fun isPhrase(text: String): Boolean {
        val words = DictionaryLookup.words(text).filterNot { DictionaryLookup.isFunctionWord(it) }
        return words.size >= 2 && words.any(::isContentWord)
    }

    private fun isContentWord(word: String): Boolean =
        !DictionaryLookup.isFunctionWord(word) && word.lowercase() !in NO_CHIP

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
        val all = words.flatMap { it.forms }
        if (covered(expression, Languages.JAPANESE, all, find)) return emptyList()
        return words.map { word ->
            DictionaryChip(
                word.text,
                word.text,
                word.forms,
                hasEntry = find(word.text, word.forms)?.let {
                    // 食べる is 食べている's entry too, though it doesn't cover all of it.
                    DictionaryLookup.covers(it.matched, word.text, Languages.JAPANESE, word.forms) ||
                        it.matched == word.forms.first().base
                } == true,
            )
        }
    }
}
