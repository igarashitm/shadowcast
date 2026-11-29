package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.transcript.TextAnchors
import io.github.igarashitm.shadowcast.transcript.TextUnits
import io.github.igarashitm.shadowcast.transcript.TimedWord

/**
 * The part of a reference transcript that the benchmarked audio covers, words [first]..[last],
 * at [startMs]..[endMs] in a timed transcript. [offsetMs] is transcript time minus audio time at
 * the first anchor: negative when the audio runs ahead, e.g. -60 000 after a one-minute ad
 * inserted at the start that the transcript lacks; null for an untimed transcript.
 * [audioStartMs]..[audioEndMs] is the audio the best-matching engine's anchors cover.
 */
data class ReferenceSpan(
    val first: Int,
    val last: Int,
    val startMs: Long,
    val endMs: Long,
    val offsetMs: Long?,
    val audioStartMs: Long = 0,
    val audioEndMs: Long = 0,
)

/**
 * Finds which part of a whole publisher transcript some audio covers, by text, for the ASR
 * benchmark (#40). Cutting the transcript at "the first N minutes" goes wrong whenever the audio
 * has speech the transcript doesn't (dynamically inserted ads, a changed intro), and every
 * engine's WER would be inflated by the mismatch.
 *
 * Each engine's output is anchored in the transcript by text ([TextAnchors]); the span covers
 * every engine's chain, so all engines are scored against the same reference text.
 */
object ReferenceAlignment {
    /** Fewer anchors than this don't establish an alignment. */
    const val MIN_ANCHORS = 4

    /** The span of [reference] that [outputs] cover; [timed] false for a transcript without times (all zero). */
    fun span(
        reference: List<TimedWord>,
        outputs: List<List<TimedWord>>,
        timed: Boolean = true,
        units: TextUnits = TextUnits.WORDS,
    ): ReferenceSpan? {
        val index = TextAnchors.index(reference, units)
        val ref = index.tokens
        if (ref.size < TextAnchors.N) return null
        var best: Pair<List<TextAnchors.Anchor>, List<TextAnchors.Token>>? = null
        var firstRef = Int.MAX_VALUE
        var lastRef = -1
        for (output in outputs) {
            val hyp = TextAnchors.tokens(output, units)
            val chain = index.chain(hyp)
            if (chain.size < MIN_ANCHORS) continue
            firstRef = minOf(firstRef, chain.first().ref)
            lastRef = maxOf(lastRef, chain.last().ref + TextAnchors.N - 1)
            if (chain.size > (best?.first?.size ?: 0)) best = chain to hyp
        }
        val (chain, hyp) = best ?: return null
        val offset = (ref[chain.first().ref].startMs - hyp[chain.first().hyp].startMs).takeIf { timed }
        val first = ref[firstRef].word
        val last = ref[lastRef].word
        return ReferenceSpan(
            first,
            last,
            reference[first].startMs,
            reference[last].startMs,
            offset,
            hyp[chain.first().hyp].startMs,
            hyp[chain.last().hyp].startMs,
        )
    }

    /** The reference words of [span] as one text. */
    fun text(reference: List<TimedWord>, span: ReferenceSpan): String =
        reference.subList(span.first, span.last + 1).joinToString(" ") { it.text }

    /** Engine output as timed words, each phrase's words at the phrase's start. */
    fun words(phrases: List<AsrBenchmarkReport.PhraseTiming>, units: TextUnits = TextUnits.WORDS): List<TimedWord> =
        phrases.flatMap { phrase -> units.of(phrase.text).map { TimedWord(it, phrase.startMs) } }
}
