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
        if (h.isEmpty() || r.isEmpty() || h == r) return false
        val hk = NameCorrector.phoneticKey(h)
        val rk = NameCorrector.phoneticKey(r)
        if (NameCorrector.distance(hk, rk) > (if (rk.length >= LONG_KEY) 1 else 0)) return false
        return NameCorrector.distance(h, r).toDouble() / maxOf(h.length, r.length) <= MAX_SPELLING_RATIO
    }

    /** [right]'s letters with [heard]'s surrounding punctuation, so sentence marks stay as shown. */
    private fun withPunctuationOf(heard: String, right: String): String =
        heard.takeWhile { !it.isLetterOrDigit() } + right.trim { !it.isLetterOrDigit() } +
            heard.takeLastWhile { !it.isLetterOrDigit() }

    private fun plain(text: String) = text.lowercase().filter { it.isLetterOrDigit() }
}
