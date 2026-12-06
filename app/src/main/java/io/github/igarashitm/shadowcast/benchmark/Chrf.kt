package io.github.igarashitm.shadowcast.benchmark

/**
 * chrF (Popović 2015), the character n-gram F-score the translation benchmark (#88) scores FLEURS
 * with, as sacrebleu computes it by default: character n-grams of order 1 to 6, whitespace removed,
 * recall weighted with β = 2. Characters are Unicode code points, so it suits Japanese, which BLEU
 * can't score without word segmentation.
 *
 * A corpus score sums each order's counts over all sentences, then averages precision and recall
 * over the orders both sides have n-grams of, and combines them into one F-score from 0 to 100.
 */
object Chrf {
    const val ORDER = 6
    private const val BETA = 2.0

    /** Matched, hypothesis and reference n-gram counts per order (index 0 is unigrams). */
    class Stats(val match: LongArray, val hyp: LongArray, val ref: LongArray) {
        operator fun plus(other: Stats) = Stats(
            LongArray(ORDER) { match[it] + other.match[it] },
            LongArray(ORDER) { hyp[it] + other.hyp[it] },
            LongArray(ORDER) { ref[it] + other.ref[it] },
        )

        companion object {
            val EMPTY = Stats(LongArray(ORDER), LongArray(ORDER), LongArray(ORDER))
        }
    }

    fun stats(hypothesis: String, reference: String): Stats {
        val hyp = codePoints(hypothesis)
        val ref = codePoints(reference)
        val match = LongArray(ORDER)
        val hypCounts = LongArray(ORDER)
        val refCounts = LongArray(ORDER)
        for (n in 1..ORDER) {
            val h = ngrams(hyp, n)
            val r = ngrams(ref, n)
            hypCounts[n - 1] = h.values.sum().toLong()
            refCounts[n - 1] = r.values.sum().toLong()
            match[n - 1] = h.entries.sumOf { (gram, count) -> minOf(count, r[gram] ?: 0).toLong() }
        }
        return Stats(match, hypCounts, refCounts)
    }

    fun sentence(hypothesis: String, reference: String): Double = score(stats(hypothesis, reference))

    /** The corpus score of (hypothesis, reference) [pairs]. */
    fun corpus(pairs: List<Pair<String, String>>): Double =
        score(pairs.fold(Stats.EMPTY) { total, (h, r) -> total + stats(h, r) })

    fun score(stats: Stats): Double {
        var precision = 0.0
        var recall = 0.0
        var orders = 0
        for (i in 0 until ORDER) {
            if (stats.hyp[i] > 0 && stats.ref[i] > 0) {
                precision += stats.match[i].toDouble() / stats.hyp[i]
                recall += stats.match[i].toDouble() / stats.ref[i]
                orders++
            }
        }
        if (orders == 0) return 0.0
        precision /= orders
        recall /= orders
        val factor = BETA * BETA
        if (precision + recall == 0.0) return 0.0
        return 100 * (1 + factor) * precision * recall / (factor * precision + recall)
    }

    private fun codePoints(text: String): IntArray = text.codePoints().filter { !Character.isWhitespace(it) }.toArray()

    private fun ngrams(chars: IntArray, n: Int): Map<String, Int> {
        val counts = HashMap<String, Int>()
        for (start in 0..chars.size - n) {
            val gram = String(chars, start, n)
            counts[gram] = (counts[gram] ?: 0) + 1
        }
        return counts
    }
}
