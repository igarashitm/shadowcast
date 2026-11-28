package io.github.igarashitm.shadowcast.benchmark

/**
 * Word error rate of a [hypothesis] against a [reference]: (substitutions + deletions +
 * insertions) / reference words, the usual ASR accuracy measure.
 *
 * Both texts are normalized first so formatting doesn't count as errors: lower case, punctuation
 * removed except apostrophes inside words, hyphens and slashes split words, "%" becomes "percent"
 * and whole numbers up to 999,999 are spelled out ("25" → "twenty five"), since engines and
 * publisher transcripts write numbers differently. Years are spelled as plain numbers too, so
 * "1990" vs "nineteen ninety" still counts; the report says so.
 */
data class WordErrorRate(val substitutions: Int, val deletions: Int, val insertions: Int, val referenceWords: Int) {
    val errors: Int get() = substitutions + deletions + insertions

    /** 0.0 for a perfect match; can exceed 1.0 with many insertions. Null without reference words. */
    val rate: Double? get() = if (referenceWords == 0) null else errors.toDouble() / referenceWords

    operator fun plus(other: WordErrorRate) = WordErrorRate(
        substitutions + other.substitutions,
        deletions + other.deletions,
        insertions + other.insertions,
        referenceWords + other.referenceWords,
    )

    companion object {
        val ZERO = WordErrorRate(0, 0, 0, 0)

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
        internal fun spell(n: Int): List<String>? = when {
            n < 0 || n > 999_999 -> null

            n < 20 -> listOf(ONES[n])

            n < 100 -> listOf(TENS[n / 10]) + if (n % 10 == 0) emptyList() else listOf(ONES[n % 10])

            n < 1_000 -> listOf(ONES[n / 100], "hundred") + if (n % 100 == 0) emptyList() else spell(n % 100).orEmpty()

            else -> spell(n / 1_000).orEmpty() + "thousand" +
                if (n % 1_000 == 0) emptyList() else spell(n % 1_000).orEmpty()
        }

        fun of(reference: String, hypothesis: String): WordErrorRate {
            val ops = alignment(normalize(reference), normalize(hypothesis))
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
        fun unmatchedWords(reference: String, hypothesis: String, minRun: Int): Int {
            var total = 0
            var run = 0
            for (op in alignment(normalize(reference), normalize(hypothesis)) + Op.MATCH) {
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
