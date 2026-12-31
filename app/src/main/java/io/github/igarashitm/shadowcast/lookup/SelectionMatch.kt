package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.asr.TimedToken
import io.github.igarashitm.shadowcast.transcript.TextAnchors
import io.github.igarashitm.shadowcast.transcript.TextUnits
import io.github.igarashitm.shadowcast.transcript.TimedWord
import kotlin.math.abs

/**
 * Finds selected transcript words in a second recognition of the same audio, for "As said here".
 *
 * The two texts are compared as [TextAnchors.normalize]d words and lined up as a whole, so order
 * and neighbours decide which of two equal words is meant, never the transcript's estimated times.
 * [TextAnchors]' own trigram chain needs three equal words in a row, too much for one phrase, so
 * this scores every way of lining them up: equal words count for it, different ones and gaps
 * against it, a long gap no more than a short one, as recognizers drop whole stretches.
 *
 * It says "not found" rather than guess: the selection's first and last word must be written the
 * same in both, be part of the best line-up, have no other place that scores nearly as well, and
 * have other equal words around them.
 */
object SelectionMatch {
    sealed interface Result {
        /** The words' start and where the next word (or the silence after them) begins. */
        data class Found(val startMs: Long, val endMs: Long) : Result

        data class NotFound(val reason: String) : Result
    }

    private const val EQUAL = 6
    private const val DIFFERENT = -2
    private const val GAP = -5

    /** How much better than any other the chosen place must score. */
    private const val CLEAR_BY = 3

    /** Words on each side of the selection that count as its neighbours. */
    private const val NEIGHBOURS = 4

    /** How far a neighbour, or the selection's last word, may be from where the transcript has it. */
    private const val MAX_SHIFT = 2

    /** The last sound of a word ends within this after its last token. */
    private const val WORD_TAIL_MS = 500L

    /**
     * Where [selected] (indexes into [words]) is in [heard]. [phrase] is the part of [words] that
     * was recognized again; those around it only help to tell words at its edges apart.
     */
    fun find(words: List<String>, selected: IntRange, phrase: IntRange, heard: List<TimedToken>): Result {
        val reference = tokens(words)
        val hyp = tokens(heard.map { it.text })
        val first = reference.indexOfFirst { it.word in selected }
        val last = reference.indexOfLast { it.word in selected }
        if (first < 0) return Result.NotFound("nothing to match in the selection")
        if (hyp.isEmpty()) return Result.NotFound("no speech recognized")
        val scores = Scores(reference.map { it.text }, hyp.map { it.text })
        val from = scores.placeOf(first) ?: return Result.NotFound(scores.whyNot(first))
        val to = scores.placeOf(last) ?: return Result.NotFound(scores.whyNot(last))
        if (to < from || abs((to - from) - (last - first)) > MAX_SHIFT) {
            return Result.NotFound("the selection's words are apart")
        }
        val near = (first - NEIGHBOURS..last + NEIGHBOURS).filter {
            it != first && it != last && reference.getOrNull(it)?.word in phrase
        }
        val equal = near.count { r ->
            val expected = if (r > last) to + (r - last) else from + (r - first)
            (expected - MAX_SHIFT..expected + MAX_SHIFT).any { h ->
                h != from && h != to && hyp.getOrNull(h)?.text == reference[r].text &&
                    (r < first) == (h < from) && (r > last) == (h > to)
            }
        }
        val needed = if (near.size > NEIGHBOURS) 2 else minOf(1, near.size)
        if (equal < needed) return Result.NotFound("the words around it differ")
        val lastHeard = heard[hyp[to].word]
        val end = heard.getOrNull(hyp[to].word + 1)?.startMs ?: Long.MAX_VALUE
        return Result.Found(heard[hyp[from].word].startMs, minOf(end, lastHeard.endMs + WORD_TAIL_MS))
    }

    private fun tokens(words: List<String>) = TextAnchors.tokens(words.map { TimedWord(it, 0) }, TextUnits.WORDS)

    /** The best score of lining up [reference] and [hyp] with word r at word h, for every r and h. */
    private class Scores(private val reference: List<String>, private val hyp: List<String>) {
        private val before = upTo(reference, hyp)
        private val after = upTo(reference.asReversed(), hyp.asReversed())
        private val best = reference.indices.maxOf { r -> hyp.indices.maxOf { h -> through(r, h) } }

        /** The word of [hyp] that reference word [r] clearly is, or null. */
        fun placeOf(r: Int): Int? {
            val h = hyp.indices.filter { hyp[it] == reference[r] }.maxByOrNull { through(r, it) } ?: return null
            val score = through(r, h)
            if (score < best) return null
            val elsewhere = hyp.indices.any { it != h && hyp[it] == hyp[h] && score - through(r, it) < CLEAR_BY }
            val other = reference.indices.any {
                it != r && reference[it] == reference[r] && score - through(it, h) < CLEAR_BY
            }
            return h.takeUnless { elsewhere || other }
        }

        fun whyNot(r: Int): String =
            if (reference[r] in hyp) "it isn't clear which word it is" else "the word was recognized differently"

        private fun through(r: Int, h: Int) =
            before[r][h] + after[reference.lastIndex - r][hyp.lastIndex - h] - score(reference[r], hyp[h])

        private fun score(a: String, b: String) = if (a == b) EQUAL else DIFFERENT

        /** The best score of a line-up that ends with a[i] at b[j]; it may start anywhere. */
        private fun upTo(a: List<String>, b: List<String>): Array<IntArray> {
            val ending = Array(a.size) { IntArray(b.size) }
            val gap = Array(a.size) { IntArray(b.size) }
            for (i in a.indices) {
                for (j in b.indices) {
                    val previous = if (i > 0 && j > 0) maxOf(0, ending[i - 1][j - 1], gap[i - 1][j - 1]) else 0
                    ending[i][j] = previous + score(a[i], b[j])
                    gap[i][j] = maxOf(
                        ending[i][j] + GAP,
                        if (i > 0) gap[i - 1][j] else GAP,
                        if (j > 0) gap[i][j - 1] else GAP,
                    )
                }
            }
            return ending
        }
    }
}
