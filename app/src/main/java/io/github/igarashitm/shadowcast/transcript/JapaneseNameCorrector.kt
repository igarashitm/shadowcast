package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.language.JapaneseMorphemes
import io.github.igarashitm.shadowcast.language.JapaneseReading
import io.github.igarashitm.shadowcast.language.JapaneseSound
import io.github.igarashitm.shadowcast.language.Morpheme

/**
 * Name correction for Japanese (#63): the recognizer writes a name it doesn't know with the wrong
 * kanji (宮側 for 宮川), in katakana (ミヤガワ) or in hiragana (みやがわ). Spelling says little
 * then, so a run of recognized text is matched to a name from the episode's metadata by its
 * reading, from Kuromoji, compared in hiragana.
 *
 * The same safety rules as the English [NameCorrector] (#45), in Japanese terms:
 * - **The vocabulary is proper nouns only:** names are what Kuromoji tags 固有名詞 in the metadata,
 *   plus unknown katakana words of three or more characters (company and product names such as
 *   サイボウズ). Common words never become names.
 * - **The recognized run is nouns:** a run of up to [MAX_MORPHEMES] morphemes, none of them a
 *   particle, verb, number, pronoun or dependent noun (なか in そのなかの), and not starting with a
 *   suffix. An honorific after it (さん, 社長) stays.
 * - **Hiragana is matched only before an honorific:** a hiragana name splits into unrelated
 *   morphemes (み・や・が・わさん, which also hides the さん), so the kana right before さん, 様,
 *   氏 or the like is compared as text, by exact reading only. The honorific is what makes it a
 *   name in the first place.
 * - **The reading must be the same** (voicing aside, [JapaneseSound]): exactly for short names, or with one kana different from
 *   [LONG_READING] kana on. Runs with digits are left alone.
 * - **The words stay 1:1:** the name's characters are spread over the words the run covered, so
 *   word times and indices are kept.
 */
class JapaneseNameCorrector(names: Collection<Name>) : NameFixer {
    data class Name(val surface: String, val reading: String)

    private val names: List<Name> = names.distinct().filter {
        it.surface.length >= 2 && it.reading.length >= MIN_READING
    }

    override val isEmpty: Boolean get() = names.isEmpty()

    override fun correct(segment: TranscriptSegment): Pair<TranscriptSegment, List<NameCorrector.Change>> {
        if (names.isEmpty() || segment.words.isEmpty()) return segment to emptyList()
        val text = segment.words.joinToString("") { it.text }
        val spans = spans(text)
        if (spans.isEmpty()) return segment to emptyList()
        var words = segment.words
        val changes = ArrayList<NameCorrector.Change>()
        for ((range, name) in spans) {
            words = replace(words, range, name.surface) ?: continue
            changes += NameCorrector.Change(text.substring(range.first, range.last + 1), name.surface)
        }
        return segment.copy(words = words) to changes
    }

    private data class Span(val range: IntRange, val name: Name)

    private fun spans(text: String): List<Span> {
        val morphemes = JapaneseMorphemes.of(text)
        val found = ArrayList<Span>()
        var i = 0
        while (i < morphemes.size) {
            val match = (minOf(MAX_MORPHEMES, morphemes.size - i) downTo 1).firstNotNullOfOrNull { n ->
                nounRun(morphemes.subList(i, i + n))?.let { (range, reading) ->
                    best(text.substring(range), reading)?.let {
                        n to
                            Span(range, it)
                    }
                }
            }
            if (match != null) {
                found += match.second
                i += match.first
            } else {
                i++
            }
        }
        for (span in kanaBeforeHonorific(text)) {
            if (found.none { it.range.first <= span.range.last && span.range.first <= it.range.last }) found += span
        }
        return found.sortedBy { it.range.first }
    }

    private fun nounRun(run: List<Morpheme>): Pair<IntRange, String>? {
        if (run.first().pos2 == Morpheme.SUFFIX) return null
        if (run.any { !eligible(it) || it.reading == null || it.surface.any(Char::isDigit) }) return null
        return (run.first().start until run.last().end) to run.joinToString("") { requireNotNull(it.reading) }
    }

    private fun eligible(m: Morpheme): Boolean = m.pos1 == Morpheme.NOUN && m.pos2 !in EXCLUDED_NOUNS &&
        !(m.pos2 == Morpheme.SUFFIX && m.pos3 == Morpheme.PERSON)

    private fun kanaBeforeHonorific(text: String): List<Span> {
        val out = ArrayList<Span>()
        for (honorific in HONORIFICS) {
            var at = text.indexOf(honorific)
            while (at > 0) {
                var runStart = at
                while (runStart > 0 && JapaneseReading.isKana(text.substring(runStart - 1, runStart))) runStart--
                for (start in runStart until at) {
                    val heard = text.substring(start, at)
                    val name = best(heard, JapaneseReading.hiragana(heard), exact = true) ?: continue
                    out += Span(start until at, name)
                    break
                }
                at = text.indexOf(honorific, at + honorific.length)
            }
        }
        return out
    }

    private fun best(surface: String, reading: String, exact: Boolean = false): Name? = names
        .filter { it.surface != surface }
        .map { it to NameCorrector.distance(JapaneseSound.unvoiced(it.reading), JapaneseSound.unvoiced(reading)) }
        .filter { (name, d) -> d == 0 || (!exact && d == 1 && name.reading.length >= LONG_READING) }
        .minByOrNull { it.second }
        ?.first

    companion object {
        private const val MAX_MORPHEMES = 3
        private const val MIN_READING = 3
        private const val LONG_READING = 5
        private const val MIN_KATAKANA_NAME = 3
        private val EXCLUDED_NOUNS = setOf("数", "代名詞", "非自立", "副詞可能", "接続詞的", "動詞非自立的", "特殊")
        private val HONORIFICS = setOf("さん", "様", "さま", "氏", "くん", "君", "ちゃん", "先生", "社長", "会長", "教授")

        /**
         * A corrector for names given as written ([NameFixers.namesIn] passes them along as
         * text), each read again with Kuromoji; a name whose reading isn't known is left out.
         */
        fun forNames(surfaces: List<String>): JapaneseNameCorrector = JapaneseNameCorrector(
            surfaces.mapNotNull { surface ->
                val morphemes = JapaneseMorphemes.of(surface)
                if (morphemes.any {
                        it.reading == null
                    }
                ) {
                    null
                } else {
                    Name(surface, morphemes.joinToString("") { requireNotNull(it.reading) })
                }
            },
        )

        /**
         * Names written in [texts] (the episode's title, show notes and the podcast's metadata):
         * runs of proper nouns (宮川大介) and each of their parts (宮川, 大介), and unknown katakana
         * words, each with its reading.
         */
        fun namesIn(texts: List<String>): List<Name> {
            val out = LinkedHashSet<Name>()
            for (text in texts) {
                val run = ArrayList<Morpheme>()
                for (m in JapaneseMorphemes.of(text) + listOf(null)) {
                    if (m != null && isName(m)) {
                        run += m
                        continue
                    }
                    if (run.size > 1) name(run)?.let(out::add)
                    for (part in run) name(listOf(part))?.let(out::add)
                    run.clear()
                }
            }
            return out.toList()
        }

        private fun isName(m: Morpheme): Boolean = m.reading != null && !m.surface.any(Char::isDigit) &&
            (
                m.isProperNoun ||
                    (
                        m.pos1 == Morpheme.NOUN && !m.known && m.surface.length >= MIN_KATAKANA_NAME &&
                            m.surface.all { it in 'ァ'..'ヺ' || it == 'ー' }
                        )
                )

        private fun name(run: List<Morpheme>): Name? =
            Name(run.joinToString("") { it.surface }, run.joinToString("") { requireNotNull(it.reading) })
                .takeIf { it.surface.length >= 2 && it.reading.length >= MIN_READING }

        /**
         * [words] with the characters [range] of their joined text replaced by [name], spread over
         * the words the range touches in proportion to how much of each it covered. A word the
         * range covers whole gets at least one character, so no word ends up empty; null when the
         * name is too short for that.
         */
        internal fun replace(words: List<TranscriptWord>, range: IntRange, name: String): List<TranscriptWord>? {
            var at = 0
            val touched = ArrayList<Touch>()
            for ((i, w) in words.withIndex()) {
                val from = maxOf(range.first, at)
                val to = minOf(range.last + 1, at + w.text.length)
                if (from <
                    to
                ) {
                    touched += Touch(i, from - at, to - at, whole = from - at == 0 && to - at == w.text.length)
                }
                at += w.text.length
            }
            val wholes = touched.count { it.whole }
            if (touched.isEmpty() || name.length < wholes) return null
            val total = touched.sumOf { it.to - it.from }
            val out = words.toMutableList()
            var given = 0
            var covered = 0
            for ((k, t) in touched.withIndex()) {
                covered += t.to - t.from
                val wholesAfter = touched.drop(k + 1).count { it.whole }
                val least = given + if (t.whole) 1 else 0
                val until = if (k == touched.lastIndex) {
                    name.length
                } else {
                    (name.length * covered / total).coerceIn(least, maxOf(least, name.length - wholesAfter))
                }
                val w = words[t.word]
                out[t.word] =
                    w.copy(text = w.text.substring(0, t.from) + name.substring(given, until) + w.text.substring(t.to))
                given = until
            }
            return out.takeIf { o -> o.all { it.text.isNotEmpty() } }
        }

        private data class Touch(val word: Int, val from: Int, val to: Int, val whole: Boolean)
    }
}
