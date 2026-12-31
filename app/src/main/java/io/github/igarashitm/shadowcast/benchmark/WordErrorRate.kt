package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.transcript.TextUnits

/**
 * Word error rate of a [hypothesis] against a [reference]: (substitutions + deletions +
 * insertions) / reference words, the usual ASR accuracy measure.
 *
 * Both texts are normalized first ([TextAnchors.normalize]) so formatting doesn't count as errors.
 * Years are spelled as plain numbers, so "1990" vs "nineteen ninety" still counts; the report
 * says so.
 */
data class WordErrorRate(val substitutions: Int, val deletions: Int, val insertions: Int, val referenceWords: Int) {
    val errors: Int get() = substitutions + deletions + insertions

    /** 0.0 for a perfect match; can exceed 1.0 with many insertions. Null without reference words. */
    val rate: Double? get() = if (referenceWords == 0) null else errors.toDouble() / referenceWords

    /**
     * The [rate] without [unmatched] insertions ([unmatchedWords] of the same texts): what's left
     * when speech the reference lacks, like an ad, isn't held against the engine.
     */
    fun rateWithout(unmatched: Int): Double? =
        if (referenceWords == 0) null else (errors - unmatched).toDouble() / referenceWords

    operator fun plus(other: WordErrorRate) = WordErrorRate(
        substitutions + other.substitutions,
        deletions + other.deletions,
        insertions + other.insertions,
        referenceWords + other.referenceWords,
    )

    companion object {
        val ZERO = WordErrorRate(0, 0, 0, 0)

        /** The words of [text] as compared ([TextAnchors.normalize]). */
        fun normalize(text: String, units: TextUnits = TextUnits.WORDS): List<String> = units.of(text)

        /** The error rate in [units]: words by default, characters (CER) for Japanese. */
        fun of(reference: String, hypothesis: String, units: TextUnits = TextUnits.WORDS): WordErrorRate {
            val ops = alignment(units.of(reference), units.of(hypothesis))
            return WordErrorRate(
                substitutions = ops.count { it == Op.SUBSTITUTE },
                deletions = ops.count { it == Op.DELETE },
                insertions = ops.count { it == Op.INSERT },
                referenceWords = ops.count { it != Op.INSERT },
            )
        }

        /**
         * Hypothesis words in runs of at least [minRun] insertions in a row: speech the reference
         * doesn't have at all, like an ad inserted into the audio, rather than misheard words.
         */
        fun unmatchedWords(
            reference: String,
            hypothesis: String,
            minRun: Int,
            units: TextUnits = TextUnits.WORDS,
        ): Int {
            var total = 0
            var run = 0
            for (op in alignment(units.of(reference), units.of(hypothesis)) + Op.MATCH) {
                if (op == Op.INSERT) {
                    run++
                } else {
                    if (run >= minRun) total += run
                    run = 0
                }
            }
            return total
        }

        /** How each word lines up: one minimum-edit alignment of [ref] and [hyp], in order. */
        private fun alignment(ref: List<String>, hyp: List<String>): List<Op> {
            val cost = Array(ref.size + 1) { IntArray(hyp.size + 1) }
            for (i in 0..ref.size) cost[i][0] = i
            for (j in 0..hyp.size) cost[0][j] = j
            for (i in 1..ref.size) {
                for (j in 1..hyp.size) {
                    val same = if (ref[i - 1] == hyp[j - 1]) 0 else 1
                    cost[i][j] = minOf(cost[i - 1][j - 1] + same, cost[i - 1][j] + 1, cost[i][j - 1] + 1)
                }
            }
            val ops = ArrayList<Op>()
            var i = ref.size
            var j = hyp.size
            while (i > 0 || j > 0) {
                val same = i > 0 && j > 0 && ref[i - 1] == hyp[j - 1]
                when {
                    i > 0 && j > 0 && cost[i][j] == cost[i - 1][j - 1] + (if (same) 0 else 1) -> {
                        ops += if (same) Op.MATCH else Op.SUBSTITUTE
                        i--
                        j--
                    }

                    i > 0 && cost[i][j] == cost[i - 1][j] + 1 -> {
                        ops += Op.DELETE
                        i--
                    }

                    else -> {
                        ops += Op.INSERT
                        j--
                    }
                }
            }
            return ops.asReversed()
        }

        private enum class Op { MATCH, SUBSTITUTE, DELETE, INSERT }
    }
}
