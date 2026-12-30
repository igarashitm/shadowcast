package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.dictionary.BaseWords
import io.github.igarashitm.shadowcast.dictionary.DictionaryEntry
import io.github.igarashitm.shadowcast.dictionary.DictionaryHit

/**
 * The model picks the dictionary sense that fits the passage (#85), for lookups in another
 * language with a bilingual entry: small models explain well in English but poorly in Japanese,
 * while the bilingual dictionary has good, human-written Japanese without knowing the context. So
 * the model chooses, in English, and the dictionary supplies the words.
 *
 * The senses of every entry of the hit are numbered in order ([number]); the model answers with a
 * number or "none" and a one-line reason, in a short fixed format a small model can follow
 * ([prompt]), read leniently ([parse]).
 */
object SensePick {
    /**
     * Sense [number] (from 1) is sense [sense] of entry [entry], with its [gloss]. [word] is whose
     * sense it is, when an inflected word's senses are offered with its base words' ("saw", "see").
     */
    data class Numbered(val number: Int, val entry: Int, val sense: Int, val gloss: String, val word: String? = null) {
        /** The gloss as a model reads it, after its [word] if it has one. */
        val text: String get() = if (word == null) gloss else "$word: $gloss"
    }

    /** What the model chose. */
    sealed interface Choice {
        data class Sense(val number: Int, val reason: String?) : Choice

        /** No sense fits the passage. */
        data object None : Choice

        /** No number in range and no "none": the lookup explains instead. */
        data object Unreadable : Choice
    }

    /** At most this many senses are offered; long entries list rarer senses last. */
    const val MAX_SENSES = 12
    private const val MAX_GLOSS_CHARS = 160
    private const val MAX_CONTEXT_CHARS = 1_200

    fun number(entries: List<DictionaryEntry>): List<Numbered> = entries.withIndex()
        .flatMap { (e, entry) -> entry.senses.indices.map { s -> e to s } }
        .take(MAX_SENSES)
        .mapIndexed { i, (e, s) -> Numbered(i + 1, e, s, entries[e].senses[s].gloss) }

    /**
     * The senses to offer for [hit], at most [max]. For a word with base words, theirs are offered
     * too, and glosses that only name the form aren't; the words share the places evenly, so the
     * many senses of one don't crowd out another's. [Numbered.entry] counts in
     * [DictionaryHit.allEntries].
     */
    fun number(hit: DictionaryHit, max: Int = MAX_SENSES): List<Numbered> {
        if (hit.bases.isEmpty()) return number(hit.entries).take(max)
        val own = hit.entries.firstOrNull()?.headword ?: hit.matched
        val words = listOf(own to hit.entries) + hit.bases.map { it.word to it.entries }
        var first = 0
        val senses = words.map { (word, entries) ->
            val start = first
            first += entries.size
            entries.flatMapIndexed { e, entry ->
                entry.senses.withIndex().filterNot { BaseWords.isFormOnly(it.value.gloss) }
                    .map { (s, sense) -> Numbered(0, start + e, s, sense.gloss, word) }
            }
        }
        val places = share(senses.map { it.size }, max)
        return senses.flatMapIndexed { i, list -> list.take(places[i]) }.mapIndexed { i, s -> s.copy(number = i + 1) }
    }

    /** Gives out [max] places one at a time in turn, to each word that still has senses left ([sizes]). */
    private fun share(sizes: List<Int>, max: Int): List<Int> {
        val places = IntArray(sizes.size)
        var left = minOf(max, sizes.sum())
        while (left > 0) {
            for (i in sizes.indices) {
                if (left > 0 && places[i] < sizes[i]) {
                    places[i]++
                    left--
                }
            }
        }
        return places.toList()
    }

    fun prompt(expression: String, context: String, source: LookupLanguage, senses: List<Numbered>): String {
        val english = source == LookupLanguage.ENGLISH
        return listOf(
            if (english) {
                "You are helping a learner of English understand a podcast."
            } else {
                "You are helping a language learner understand a podcast."
            },
            "Which dictionary sense of the ${if (english) "" else "${source.englishName} "}expression " +
                "\"${expression.trim()}\" fits this passage?",
            "\"${clip(context, MAX_CONTEXT_CHARS)}\"",
            "",
            "Senses:",
            senses.joinToString("\n") { "${it.number}. ${clip(it.text, MAX_GLOSS_CHARS)}" },
            "",
            "Answer in exactly this format, in English:",
            "Sense: <the number of the sense that fits, or none>",
            "Reason: <one short sentence>",
        ).joinToString("\n")
    }

    private val SENSE = Regex("sense\\s*[:：]\\s*\\**\\s*(\\d+|none)", RegexOption.IGNORE_CASE)
    private val REASON = Regex("reason\\s*[:：]\\s*\\**\\s*(.+)", RegexOption.IGNORE_CASE)
    private val BARE = Regex("^\\s*(\\d+|none)\\b", RegexOption.IGNORE_CASE)

    /** The model's [answer] among [count] senses. */
    fun parse(answer: String, count: Int): Choice {
        val picked = (SENSE.find(answer) ?: BARE.find(answer))?.groupValues?.get(1) ?: return Choice.Unreadable
        if (picked.equals("none", ignoreCase = true)) return Choice.None
        val number = picked.toIntOrNull()?.takeIf { it in 1..count } ?: return Choice.Unreadable
        val reason = REASON.find(answer)?.groupValues?.get(1)?.trim()?.trimEnd('*')?.trim()?.ifEmpty { null }
        return Choice.Sense(number, reason)
    }

    private fun clip(text: String, max: Int): String = text.trim().replace(Regex("\\s+"), " ").let {
        if (it.length <= max) it else it.take(max) + "…"
    }
}
