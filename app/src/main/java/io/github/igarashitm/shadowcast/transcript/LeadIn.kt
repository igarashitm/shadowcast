package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.audio.Resampler
import kotlin.math.abs

/**
 * Audio from just before a piece that is about to be re-recognized, and the words already
 * recognized in and before it.
 *
 * The Basic recognizer rejects short pieces that start mid-sentence with NO_SPEECH_DETECTED, and
 * silence padding rarely helps: it seems to need real speech before it starts emitting words.
 * Sending this audio ahead of the piece gives it that; the words it recognizes for the lead-in are
 * then removed by aligning them against [tokens] ([LeadInOverlap]).
 *
 * [tokens] reach further back than [samples] on purpose: the alignment only has to find where the
 * recognized lead-in ends, and a lead-in that starts mid-word may not repeat the first known words.
 */
class LeadIn(
    /** 16 kHz mono PCM ending at [endMs]. */
    val samples: ShortArray,
    val endMs: Long,
    val tokens: List<String>,
) {
    val durationMs: Long get() = samples.size * 1000L / Resampler.TARGET_SAMPLE_RATE

    /**
     * The lead-in for audio following [samples], which start where this one ends and were
     * recognized as [text]: the last [maxMs] of audio and the last [maxTokens] words.
     */
    fun extend(samples: ShortArray, endMs: Long, text: String, maxMs: Long, maxTokens: Int): LeadIn =
        start(this.samples + samples, endMs, tokens + WordTimingEstimator.tokenize(text), maxMs, maxTokens)

    companion object {
        /** A lead-in from [samples] alone, for when no adjacent audio came before them. */
        fun start(samples: ShortArray, endMs: Long, text: String, maxMs: Long, maxTokens: Int): LeadIn =
            start(samples, endMs, WordTimingEstimator.tokenize(text), maxMs, maxTokens)

        /**
         * Extends [before] with [samples] when they follow it directly, otherwise starts over:
         * audio separated by a gap doesn't lead into the next piece.
         */
        fun after(
            before: LeadIn?,
            samples: ShortArray,
            startMs: Long,
            endMs: Long,
            text: String,
            maxMs: Long,
            maxTokens: Int,
        ): LeadIn = before?.takeIf { it.endMs == startMs }?.extend(samples, endMs, text, maxMs, maxTokens)
            ?: start(samples, endMs, text, maxMs, maxTokens)

        private fun start(
            samples: ShortArray,
            endMs: Long,
            tokens: List<String>,
            maxMs: Long,
            maxTokens: Int,
        ): LeadIn {
            val maxSamples = (maxMs * Resampler.TARGET_SAMPLE_RATE / 1000).toInt()
            val kept = if (samples.size >
                maxSamples
            ) {
                samples.copyOfRange(samples.size - maxSamples, samples.size)
            } else {
                samples
            }
            return LeadIn(kept, endMs, tokens.takeLast(maxTokens))
        }
    }
}

/** How the words recognized for a lead-in were told apart from the piece's own words. */
enum class OverlapMatch {
    /** The recognized prefix lined up with the known words and was dropped. */
    MATCHED,

    /** Nothing was known about the lead-in, so there was nothing to drop. */
    NOTHING_KNOWN,

    /** No recognized prefix lined up with the known words; everything was kept. */
    NOT_FOUND,

    /** Something lined up, but too weakly to be sure; everything was kept. */
    UNCERTAIN,
}

/**
 * The words of a lead-in recognition split into the [dropped] lead-in prefix and the [kept] rest.
 * [match] is how the text lined up and [textDropped] what the text alone would drop; [timed] is how
 * many words the timing put in the lead-in, or null without enough partials ([LeadInTiming]).
 */
data class Overlap(
    val dropped: List<String>,
    val kept: List<String>,
    val match: OverlapMatch,
    val timed: Int? = null,
    val textDropped: Int = dropped.size,
) {
    /** Text and timing found different lead-in words, which is worth a look in the debug log. */
    val disagree: Boolean
        get() = timed != null && (if (match == OverlapMatch.MATCHED) textDropped != timed else timed > 0)
}

/**
 * Removes the words at the start of a recognition that repeat the lead-in ([LeadIn]).
 *
 * The recognized prefix is aligned against the end of the known words with a local alignment over
 * normalized tokens: the lead-in may start anywhere in the known words, the recognizer may garble
 * a word cut by the lead-in's start, drop a word or hear one differently. The recognized side must
 * start at its first word, since everything before the matched part is lead-in too.
 *
 * Dropping a word the piece really said loses it for good, while keeping a duplicate only repeats
 * it, so a weak alignment keeps everything ([OverlapMatch.UNCERTAIN]): it takes [MIN_MATCHES]
 * matching words, or a single one that is both the first recognized and the last known word, and
 * at least half of the dropped words must match.
 *
 * Text alone misses lead-in words that were never recognized before (the previous piece lost
 * them), and would credit them to the piece. So when the partial results tell how many words were
 * heard during the lead-in ([LeadInTiming]), those are dropped too: the larger cut wins when the
 * text matched, and the timing decides when it didn't.
 */
object LeadInOverlap {
    const val MIN_MATCHES = 2
    private const val MATCH = 2
    private const val MISMATCH = -1
    private const val GAP = -1
    private const val FUZZY_MIN_LENGTH = 4

    /** Splits [recognized] by the text alignment against [known] and, when given, the [timed] count. */
    fun strip(recognized: List<String>, known: List<String>, timed: Int?): Overlap {
        val text = strip(recognized, known)
        if (timed == null) return text
        val byTiming = timed.coerceIn(0, recognized.size)
        val drop = if (text.match == OverlapMatch.MATCHED) maxOf(text.dropped.size, byTiming) else byTiming
        return Overlap(recognized.take(drop), recognized.drop(drop), text.match, byTiming, text.dropped.size)
    }

    fun strip(recognized: List<String>, known: List<String>): Overlap {
        if (known.isEmpty()) return Overlap(emptyList(), recognized, OverlapMatch.NOTHING_KNOWN)
        val r = recognized.map(::normalize)
        val k = known.map(::normalize)
        val score = Array(r.size + 1) { IntArray(k.size + 1) }
        val matches = Array(r.size + 1) { IntArray(k.size + 1) }
        for (i in 1..r.size) score[i][0] = score[i - 1][0] + GAP
        var best = Triple(0, 0, 0)
        var bestScore = 0
        for (i in 1..r.size) {
            for (j in 1..k.size) {
                val same = similar(r[i - 1], k[j - 1])
                val diagonal = score[i - 1][j - 1] + if (same) MATCH else MISMATCH
                val skipRecognized = score[i - 1][j] + GAP
                val skipKnown = score[i][j - 1] + GAP
                score[i][j] = maxOf(diagonal, skipRecognized, skipKnown)
                matches[i][j] = when (score[i][j]) {
                    diagonal -> matches[i - 1][j - 1] + if (same) 1 else 0
                    skipRecognized -> matches[i - 1][j]
                    else -> matches[i][j - 1]
                }
                if (score[i][j] > bestScore) {
                    bestScore = score[i][j]
                    best = Triple(i, j, matches[i][j])
                }
            }
        }
        val (dropCount, lastKnown, matched) = best
        if (matched == 0) return Overlap(emptyList(), recognized, OverlapMatch.NOT_FOUND)
        val singleAtSeam = matched == 1 && dropCount == 1 && lastKnown == k.size
        if ((matched < MIN_MATCHES && !singleAtSeam) || matched * 2 < dropCount) {
            return Overlap(emptyList(), recognized, OverlapMatch.UNCERTAIN)
        }
        return Overlap(recognized.take(dropCount), recognized.drop(dropCount), OverlapMatch.MATCHED)
    }

    /** [progress] for the kept words only: counts no longer include the [dropped] lead-in words. */
    fun withoutDropped(progress: List<RecognitionProgress>, dropped: Int): List<RecognitionProgress> =
        if (dropped == 0) {
            progress
        } else {
            progress.map { it.copy(wordCount = (it.wordCount - dropped).coerceAtLeast(0)) }
        }

    private fun normalize(token: String): String = token.lowercase().filter { it.isLetterOrDigit() }

    private fun similar(a: String, b: String): Boolean = a.isNotEmpty() &&
        (a == b || (minOf(a.length, b.length) >= FUZZY_MIN_LENGTH && withinOneEdit(a, b)))

    private fun withinOneEdit(a: String, b: String): Boolean {
        if (abs(a.length - b.length) > 1) return false
        val (short, long) = if (a.length <= b.length) a to b else b to a
        var i = 0
        while (i < short.length && short[i] == long[i]) i++
        return if (short.length == long.length) {
            short.substring(i + 1) == long.substring(i + 1)
        } else {
            short.substring(i) == long.substring(i + 1)
        }
    }
}

/**
 * When words were heard, from the partial results: each rise in the word count marks where its
 * first new word starts ([WordTimingEstimator.checkpoints], corrected for the recognizer's lag).
 * Both functions return null when the result had too few partials to tell, as always with Gemini
 * Nano, which sends final text only: the text alone then decides what repeats the lead-in.
 */
object LeadInTiming {
    /**
     * Less than the lag's ±0.5 s noise: a word counts as heard in the lead-in only when it started
     * this long before the piece, so a piece's first word isn't dropped for arriving early.
     */
    const val MARGIN_MS = 300L

    /**
     * How many words started before [boundaryMs], the end of the lead-in. Words that only a final
     * result added have no known time and aren't counted: a repeated word costs less than a lost one.
     */
    fun wordsBefore(
        progress: List<RecognitionProgress>,
        processingMs: Long,
        audioStartMs: Long,
        audioEndMs: Long,
        boundaryMs: Long,
        lagMs: Long,
    ): Int? {
        val checkpoints = WordTimingEstimator.checkpoints(progress, processingMs, audioStartMs, audioEndMs, lagMs)
        if (checkpoints.isEmpty()) return null
        val last = checkpoints.lastOrNull { it.ms <= boundaryMs - MARGIN_MS } ?: return 0
        return progress.filter { !it.final && it.wordCount > last.wordIndex }.minBy { it.atMs }.wordCount
    }

    /**
     * Where the words heard so far end, as far as timing can tell: the start of the last batch of
     * words to appear. Cutting there is safe for a retry of the rest, because the words after it
     * are known text and get stripped from the retry's lead-in again.
     */
    fun lastWordStart(
        progress: List<RecognitionProgress>,
        processingMs: Long,
        audioStartMs: Long,
        audioEndMs: Long,
        lagMs: Long,
    ): Long? = WordTimingEstimator.checkpoints(progress, processingMs, audioStartMs, audioEndMs, lagMs).lastOrNull()?.ms
}
