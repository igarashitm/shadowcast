package io.github.igarashitm.shadowcast.benchmark

/** A word and when it starts: in transcript time for a reference, in audio time for engine output. */
data class TimedWord(val text: String, val startMs: Long)

/**
 * The part of a reference transcript that the benchmarked audio covers, words [first]..[last].
 * [offsetMs] is transcript time minus audio time at the first anchor: negative when the audio
 * runs ahead, e.g. -60 000 after a one-minute ad inserted at the start that the transcript lacks.
 */
data class ReferenceSpan(val first: Int, val last: Int, val startMs: Long, val endMs: Long, val offsetMs: Long?)

/**
 * Finds which part of a whole publisher transcript some audio covers, by text, for the ASR
 * benchmark (#40). Cutting the transcript at "the first N minutes" goes wrong whenever the audio
 * has speech the transcript doesn't (dynamically inserted ads, a changed intro), and every
 * engine's WER would be inflated by the mismatch.
 *
 * Word trigrams that occur at most [MAX_OCCURRENCES] times in the transcript serve as anchors; the
 * longest chain of anchors in order on both sides is the alignment, which stays cheap for an
 * hour-long transcript and ignores output that matches nothing (the ad). The span covers every
 * engine's chain, so all engines are scored against the same reference text.
 */
object ReferenceAlignment {
    const val N = 3
    const val MAX_OCCURRENCES = 3

    /** Fewer anchors than this don't establish an alignment. */
    const val MIN_ANCHORS = 4

    private data class Token(val text: String, val word: Int, val startMs: Long)

    private data class Anchor(val hyp: Int, val ref: Int)

    fun span(reference: List<TimedWord>, outputs: List<List<TimedWord>>): ReferenceSpan? {
        val ref = tokens(reference)
        if (ref.size < N) return null
        val positions = HashMap<String, MutableList<Int>>()
        for (i in 0..ref.size - N) positions.getOrPut(key(ref, i)) { mutableListOf() } += i
        positions.values.removeAll { it.size > MAX_OCCURRENCES }

        var best: Pair<List<Anchor>, List<Token>>? = null
        var firstRef = Int.MAX_VALUE
        var lastRef = -1
        for (output in outputs) {
            val hyp = tokens(output)
            val chain = chain((0..hyp.size - N).flatMap { h -> positions[key(hyp, h)].orEmpty().map { Anchor(h, it) } })
            if (chain.size < MIN_ANCHORS) continue
            firstRef = minOf(firstRef, chain.first().ref)
            lastRef = maxOf(lastRef, chain.last().ref + N - 1)
            if (chain.size > (best?.first?.size ?: 0)) best = chain to hyp
        }
        val (chain, hyp) = best ?: return null
        val offset = ref[chain.first().ref].startMs - hyp[chain.first().hyp].startMs
        val first = ref[firstRef].word
        val last = ref[lastRef].word
        return ReferenceSpan(first, last, reference[first].startMs, reference[last].startMs, offset)
    }

    /** The reference words of [span] as one text. */
    fun text(reference: List<TimedWord>, span: ReferenceSpan): String =
        reference.subList(span.first, span.last + 1).joinToString(" ") { it.text }

    /** Engine output as timed words, each phrase's words at the phrase's start. */
    fun words(phrases: List<AsrBenchmarkReport.PhraseTiming>): List<TimedWord> =
        phrases.flatMap { phrase -> WordErrorRate.normalize(phrase.text).map { TimedWord(it, phrase.startMs) } }

    private fun tokens(words: List<TimedWord>): List<Token> = words.withIndex().flatMap { (i, word) ->
        WordErrorRate.normalize(word.text).map { Token(it, i, word.startMs) }
    }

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
