package io.github.igarashitm.shadowcast.transcript

/**
 * Corrects recognized words against the episode's untimed publisher transcript (#45, #57), for
 * when the recognized text is what's shown: the user chose the on-device transcript, or timing
 * the publisher's failed. That transcript is the right text for this very audio, which makes it a
 * far better reference than names gathered from the show notes ([NameCorrector]).
 *
 * Rare trigrams anchor the two texts ([TextAnchors]); between two anchors, where the gap is short
 * on both sides ([MAX_GAP]), words are paired one to one in order, and a recognized word is
 * replaced only when its paired word sounds the same ([NameCorrector.phoneticKey]) and is spelled
 * similarly. Anything less certain is left as recognized. Word times and indices are kept.
 *
 * On a real episode (TB336FU, "The era of the Small Giant") that was still too eager, so some
 * pairs are never touched ([protected]): words with digits ("November9th," became "November",
 * dropping the date), all-caps words (the conference "AIE" became "AI"), and pairs that differ
 * only in inflection ("want"/"wanted", "everybody"/"everybody's"): the publisher's text is edited
 * and often changes tense or contractions, while the recognizer heard what was said. An
 * inflection pair is only corrected when the publisher word is a name (capitalized) that sounds
 * exactly like the recognized one.
 */
object TranscriptCorrector {
    const val MAX_GAP = 6
    private const val MAX_SPELLING_RATIO = 0.5
    private const val LONG_KEY = 4

    data class Change(val from: String, val to: String)

    private data class Spot(val segment: Int, val word: Int)

    fun correct(
        segments: List<TranscriptSegment>,
        paragraphs: List<TranscriptParagraph>,
    ): Pair<List<TranscriptSegment>, List<Change>> {
        val refWords = paragraphs.flatMap { p -> p.text.split(Regex("\\s+")).filter { it.isNotBlank() } }
        val spots = segments.flatMapIndexed { s, segment -> segment.words.indices.map { Spot(s, it) } }
        val hypWords = spots.map { segments[it.segment].words[it.word].text }
        val refTokens = TextAnchors.tokens(refWords.map { TimedWord(it, 0) })
        val hypTokens = TextAnchors.tokens(hypWords.map { TimedWord(it, 0) })
        val chain = TextAnchors.Index(refTokens).chain(hypTokens)
        if (chain.isEmpty()) return segments to emptyList()

        val replaced = HashMap<Int, String>()
        val changes = mutableListOf<Change>()
        for ((a, b) in chain.zipWithNext()) {
            val refFrom = refTokens[a.ref + TextAnchors.N - 1].word + 1
            val refTo = refTokens[b.ref].word
            val hypFrom = hypTokens[a.hyp + TextAnchors.N - 1].word + 1
            val hypTo = hypTokens[b.hyp].word
            val refGap = refTo - refFrom
            if (refGap <= 0 || refGap != hypTo - hypFrom || refGap > MAX_GAP) continue
            for (k in 0 until refGap) {
                val heard = hypWords[hypFrom + k]
                val right = refWords[refFrom + k]
                if (!confident(heard, right)) continue
                replaced[hypFrom + k] = withPunctuationOf(heard, right)
                changes += Change(heard, right.trim { !it.isLetterOrDigit() })
            }
        }
        if (replaced.isEmpty()) return segments to emptyList()
        val out = segments.map { it.words.toMutableList() }
        for ((i, text) in replaced) {
            val spot = spots[i]
            out[spot.segment][spot.word] = out[spot.segment][spot.word].copy(text = text)
        }
        return segments.mapIndexed { s, segment -> segment.copy(words = out[s]) } to changes
    }

    /** [heard] and [right] differ but sound alike and are spelled alike. */
    private fun confident(heard: String, right: String): Boolean {
        val h = plain(heard)
        val r = plain(right)
        if (h.isEmpty() || r.isEmpty() || h == r || protected(heard) || protected(right)) return false
        val hk = NameCorrector.phoneticKey(h)
        val rk = NameCorrector.phoneticKey(r)
        if (inflectionOnly(h, r)) return isName(right) && hk == rk
        if (NameCorrector.distance(hk, rk) > (if (rk.length >= LONG_KEY) 1 else 0)) return false
        return NameCorrector.distance(h, r).toDouble() / maxOf(h.length, r.length) <= MAX_SPELLING_RATIO
    }

    /** Words never changed or used as a replacement: with digits, or all capitals (acronyms). */
    internal fun protected(word: String): Boolean {
        if (word.any { it.isDigit() }) return true
        val letters = word.filter { it.isLetter() }
        return letters.length >= 2 && letters.all { it.isUpperCase() }
    }

    /** [word] without the endings English inflection adds, so "wanted" and "want" compare equal. */
    internal fun stem(word: String): String {
        val w = word.lowercase().filter { it.isLetter() }
        for ((suffix, replacement) in INFLECTIONS) {
            val rest = w.length - suffix.length
            if (w.endsWith(suffix) && rest >= (if (replacement.isEmpty()) MIN_STEM else MIN_STEM - 1)) {
                return w.dropLast(suffix.length) + replacement
            }
        }
        return w
    }

    /** [a] and [b] are one word in two inflections: either, or its stem, is the other's. */
    internal fun inflectionOnly(a: String, b: String): Boolean =
        setOf(a, stem(a)).intersect(setOf(b, stem(b))).isNotEmpty()

    private const val MIN_STEM = 3

    private fun isName(word: String): Boolean = word.trim { !it.isLetterOrDigit() }.firstOrNull()?.isUpperCase() == true

    /** Longest first; "'s" is gone after [plain], so a contraction looks like a plural "s". */
    private val INFLECTIONS = listOf(
        "ies" to "y",
        "ied" to "y",
        "ing" to "",
        "ed" to "",
        "es" to "",
        "s" to "",
        "d" to "",
    )

    /** [right]'s letters with [heard]'s surrounding punctuation, so sentence marks stay as shown. */
    private fun withPunctuationOf(heard: String, right: String): String =
        heard.takeWhile { !it.isLetterOrDigit() } + right.trim { !it.isLetterOrDigit() } +
            heard.takeLastWhile { !it.isLetterOrDigit() }

    private fun plain(text: String) = text.lowercase().filter { it.isLetterOrDigit() }
}
