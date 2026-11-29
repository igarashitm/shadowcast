package io.github.igarashitm.shadowcast.transcript

/** A word and when it starts: in transcript time for a reference, in audio time for recognized speech. */
data class TimedWord(val text: String, val startMs: Long)

/**
 * Matches recognized speech against a known transcript by text, shared by publisher transcript
 * sync (#56) and the ASR benchmark's reference (#40).
 *
 * Texts are compared as [normalize]d words. Word trigrams that occur at most [MAX_OCCURRENCES]
 * times in the reference serve as anchors; the longest chain of anchors in order on both sides
 * ([chain]) is the alignment. That stays cheap for an hour-long transcript, ignores speech the
 * reference doesn't have (an inserted ad), and tolerates misrecognized words between anchors.
 */
object TextAnchors {
    const val N = 3
    const val MAX_OCCURRENCES = 3

    /** Where a normalized word comes from: the [word] index in the input and its time. */
    data class Token(val text: String, val word: Int, val startMs: Long)

    /** A trigram found at [hyp] in the recognized tokens and at [ref] in the reference tokens. */
    data class Anchor(val hyp: Int, val ref: Int)

    /**
     * Lower case, punctuation removed except apostrophes inside words, hyphens and slashes split
     * words, "%" becomes "percent" and whole numbers up to 999,999 are spelled out ("25" → "twenty
     * five"), since recognizers and publisher transcripts write numbers differently.
     */
    fun normalize(text: String): List<String> = text.lowercase()
        .replace(Regex("[-‐–—/]"), " ")
        .replace("%", " percent")
        .replace(Regex("(?<=\\d),(?=\\d{3})"), "")
        .replace('’', '\'')
        .split(Regex("\\s+"))
        .map { word -> word.filter { it.isLetterOrDigit() || it == '\'' }.trim('\'') }
        .filter { it.isNotEmpty() }
        .flatMap { word -> word.toIntOrNull()?.let(::spell) ?: listOf(word) }

    private val ONES = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val TENS = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

    /** [n] in words, or null outside 0..999,999 (left as written). */
    fun spell(n: Int): List<String>? = when {
        n < 0 || n > 999_999 -> null

        n < 20 -> listOf(ONES[n])

        n < 100 -> listOf(TENS[n / 10]) + if (n % 10 == 0) emptyList() else listOf(ONES[n % 10])

        n < 1_000 -> listOf(ONES[n / 100], "hundred") + if (n % 100 == 0) emptyList() else spell(n % 100).orEmpty()

        else -> spell(n / 1_000).orEmpty() + "thousand" +
            if (n % 1_000 == 0) emptyList() else spell(n % 1_000).orEmpty()
    }

    /** [words] as tokens in [units]: words by default, characters for Japanese ([TextUnits]). */
    fun tokens(words: List<TimedWord>, units: TextUnits = TextUnits.WORDS): List<Token> =
        words.withIndex().flatMap { (i, word) ->
            units.of(word.text).map { Token(it, i, word.startMs) }
        }

    /** Positions of the reference's rare trigrams, to look recognized trigrams up in. */
    class Index(val tokens: List<Token>) {
        private val positions: Map<String, List<Int>> = HashMap<String, MutableList<Int>>().apply {
            for (i in 0..tokens.size - N) getOrPut(key(tokens, i)) { mutableListOf() } += i
            values.removeAll { it.size > MAX_OCCURRENCES }
        }

        /** The longest chain of anchors between [hyp] and these tokens, in order on both sides. */
        fun chain(hyp: List<Token>): List<Anchor> =
            chain((0..hyp.size - N).flatMap { h -> positions[key(hyp, h)].orEmpty().map { Anchor(h, it) } })
    }

    fun index(reference: List<TimedWord>, units: TextUnits = TextUnits.WORDS) = Index(tokens(reference, units))

    private fun key(tokens: List<Token>, at: Int) = (at until at + N).joinToString(" ") { tokens[it].text }

    /** The longest chain of [anchors] increasing on both sides (longest increasing subsequence). */
    private fun chain(anchors: List<Anchor>): List<Anchor> {
        val sorted = anchors.sortedWith(compareBy<Anchor> { it.hyp }.thenByDescending { it.ref })
        val tails = ArrayList<Int>()
        val previous = IntArray(sorted.size) { -1 }
        for ((i, anchor) in sorted.withIndex()) {
            var lo = 0
            var hi = tails.size
            while (lo < hi) {
                val mid = (lo + hi) / 2
                if (sorted[tails[mid]].ref < anchor.ref) lo = mid + 1 else hi = mid
            }
            if (lo > 0) previous[i] = tails[lo - 1]
            if (lo == tails.size) tails += i else tails[lo] = i
        }
        val chain = ArrayList<Anchor>()
        var at = tails.lastOrNull() ?: return emptyList()
        while (at >= 0) {
            chain += sorted[at]
            at = previous[at]
        }
        return chain.asReversed()
    }
}
