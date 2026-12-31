package io.github.igarashitm.shadowcast.dictionary

import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.language.WordForm

/**
 * What a lookup found in a pack: the entries for [headwordKey], the text that led there, and the
 * [bases] it is a form of, when its entries name them ([BaseWords]).
 */
data class DictionaryHit(
    val headwordKey: String,
    val matched: String,
    val entries: List<DictionaryEntry>,
    val bases: List<BaseWord> = emptyList(),
) {
    /** The word's own entries say only which form of [bases] it is ("brought"), so theirs have the meanings. */
    val formOnly: Boolean
        get() = bases.isNotEmpty() && entries.all { entry -> entry.senses.all { BaseWords.isFormOnly(it.gloss) } }

    /** The word's own entries, then those of its [bases]: what [SensePick.Numbered.entry] counts in. */
    val allEntries: List<DictionaryEntry> get() = entries + bases.flatMap { it.entries }
}

/**
 * Finds a selection in a dictionary pack (#50). Multi-word expressions come first, since a learner
 * selecting "got the hang of it" wants the idiom, not "got": every run of the selection's words is
 * tried, longest first, as written and with its first word reduced to a dictionary form
 * ([Lemmatizer]), and each candidate also through the pack's forms ("got the hang of" → "get the
 * hang of"). A form with an entry of its own keeps it, with its base words' beside it ([BaseWords]).
 * Japanese is tried as selected and in Kuromoji's dictionary form (食べました → 食べる).
 */
object DictionaryLookup {
    /** Words of a selection tried together at most; idioms are rarely longer. */
    const val MAX_WORDS = 6

    fun find(
        pack: DictionaryPack,
        expression: String,
        language: String,
        forms: List<WordForm> = emptyList(),
    ): DictionaryHit? {
        for (candidate in candidates(expression, language, forms)) {
            val key = DictionaryPack.key(candidate)
            if (key.isEmpty()) continue
            pack.entries(key).takeIf { it.isNotEmpty() }?.let {
                val bases = if (language == Languages.ENGLISH) BaseWords.of(pack, key, it) else emptyList()
                return DictionaryHit(key, candidate, it, bases)
            }
            for (lemma in pack.lemmas(key)) {
                pack.entries(lemma).takeIf { it.isNotEmpty() }?.let { return DictionaryHit(lemma, candidate, it) }
            }
        }
        return null
    }

    /**
     * [find] over [packs], tried in order: the first hit that covers the whole selection, so an idiom
     * only a later pack has comes before one of its words in an earlier one; else the first hit.
     */
    fun <P> findIn(
        packs: List<P>,
        expression: String,
        language: String,
        forms: List<WordForm> = emptyList(),
        pack: (P) -> DictionaryPack?,
    ): Pair<P, DictionaryHit>? {
        var partial: Pair<P, DictionaryHit>? = null
        for (p in packs) {
            val hit = pack(p)?.let { find(it, expression, language, forms) } ?: continue
            if (covers(hit.matched, expression, language, forms)) return p to hit
            if (partial == null) partial = p to hit
        }
        return partial
    }

    /**
     * Whether a hit found through [matched] (the candidate that led to it) covers the whole
     * selection [expression], or only part of it, as when a multi-word selection without an entry
     * falls back to its first word (#85). An idiom found as written or in its dictionary form covers
     * it, as does one that leaves out a single word around it ("got the hang of" in "got the hang of
     * it"); the one word left out has to be a function word ([FUNCTION_WORDS]). Japanese is covered by the selection itself or the selection with its last morpheme in
     * dictionary form, or by its first morpheme's dictionary form when the rest only inflects it (食べる
     * for 食べました), not by one morpheme of a compound.
     */
    fun covers(matched: String, expression: String, language: String, forms: List<WordForm> = emptyList()): Boolean {
        if (language == Languages.JAPANESE) {
            if (forms.size <= 1) return true
            val whole = setOf(
                expression.trim { !it.isLetterOrDigit() },
                forms.dropLast(1).joinToString("") { it.surface } + (forms.last().base ?: forms.last().surface),
            )
            val inflected = forms.first().base == matched && forms.drop(1).all { it.pos in INFLECTION }
            return matched in whole || inflected
        }
        val selected = words(expression).map { it.lowercase() }
        if (selected.size <= 1) return true
        val found = words(matched).map { it.lowercase() }
        if (found.size < 2) return false
        val (longer, shorter) = if (found.size >= selected.size) found to selected else selected to found
        return when (longer.size - shorter.size) {
            0 -> sameWords(longer, shorter)

            1 -> longer.indices.any { i ->
                longer[i] in FUNCTION_WORDS && sameWords(longer.filterIndexed { j, _ -> j != i }, shorter)
            }

            else -> false
        }
    }

    /**
     * Words an idiom's entry may leave out of a selection, or add to it, and still be the same
     * idiom: articles, object and possessive pronouns, and "to" ("got the hang of" in "got the hang
     * of it", "a piece of cake" for "piece of cake"). A content word left out ("phone" in "pick up
     * the phone") means the entry is for something else.
     */
    private val FUNCTION_WORDS = setOf(
        "a", "an", "the", "it", "them", "him", "her", "me", "us", "you", "one's", "someone's", "my", "your",
        "his", "its", "our", "their", "to",
    )

    /** An article, pronoun or "to": no chip of its own (#87), and an entry may leave it out ([covers]). */
    fun isFunctionWord(word: String): Boolean = word.lowercase() in FUNCTION_WORDS

    /** Word by word the same, allowing the forms the lemmatizer relates ("got" and "get"). */
    private fun sameWords(a: List<String>, b: List<String>): Boolean = a.size == b.size &&
        a.indices.all { i -> a[i] == b[i] || b[i] in Lemmatizer.english(a[i]) || a[i] in Lemmatizer.english(b[i]) }

    /** Parts of speech that only inflect the word before them (食べ・まし・た), so its dictionary form covers them. */
    private val INFLECTION = setOf("助動詞", "助詞")

    /** [text]'s words without the punctuation around them, as selections are matched. */
    fun words(text: String): List<String> = text.split(Regex("\\s+"))
        .map { w -> w.trim { !it.isLetterOrDigit() && it != '\'' && it != '-' } }
        .filter { it.isNotEmpty() }

    /** What to look up, most specific first. */
    fun candidates(expression: String, language: String, forms: List<WordForm> = emptyList()): List<String> {
        val out = linkedSetOf<String>()
        if (language == Languages.JAPANESE) {
            out += expression.trim { !it.isLetterOrDigit() }
            if (forms.isNotEmpty()) {
                out += forms.dropLast(1).joinToString("") { it.surface } + (forms.last().base ?: forms.last().surface)
                forms.first().base?.let { out += it }
                for (form in forms) form.base?.let { out += it }
            }
            return out.filter { it.isNotBlank() }
        }
        val words = expression.split(Regex("\\s+")).map { w ->
            w.trim { !it.isLetterOrDigit() && it != '\'' && it != '-' }
        }
            .filter { it.isNotEmpty() }.take(MAX_WORDS)
        for (length in words.size downTo 1) {
            for (start in 0..words.size - length) {
                val run = words.subList(start, start + length)
                out += run.joinToString(" ")
                for (lemma in Lemmatizer.english(run.first()).drop(1)) {
                    out +=
                        (listOf(lemma) + run.drop(1)).joinToString(" ")
                }
            }
        }
        return out.toList()
    }
}

/**
 * Which pack answers a lookup (#50), keeping answers in the lookup language the user chose (an
 * owner rule: never back into the transcript's language): a dictionary of the expression's own
 * language when the lookup language is the same; else a bilingual pack into the lookup language
 * (JMdict for Japanese → English, en-ja for English → Japanese); else the expression's
 * own-language dictionary, with its definitions translated into the lookup language. The
 * translated one is also the fallback when the bilingual pack has no entry (#82), or has only a
 * word of the selection and the other covers it all.
 */
object DictionaryRouting {
    data class Route(val packId: String, val translateGlosses: Boolean)

    fun id(source: String, target: String) = "$source-$target"

    /** The packs to try, in order, among the [installed] ones. */
    fun routes(source: String, answer: String, installed: Set<String>): List<Route> = if (source == answer) {
        listOf(Route(id(source, source), false)).filter { it.packId in installed }
    } else {
        listOf(Route(id(source, answer), false), Route(id(source, source), true)).filter { it.packId in installed }
    }

    fun route(source: String, answer: String, installed: Set<String>): Route? =
        routes(source, answer, installed).firstOrNull()
}
