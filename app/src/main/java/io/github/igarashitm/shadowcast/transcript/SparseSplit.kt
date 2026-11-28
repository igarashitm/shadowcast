package io.github.igarashitm.shadowcast.transcript

/**
 * Decides when to re-recognize a phrase in halves because the result looks like it lost speech.
 *
 * The Basic recognizer sometimes returns only the last few words of a long phrase without any
 * error: e.g. 11 s of conversation came back as the final 1.5 s ("Out of control, and I love it.
 * Like, I have to say."). The text is then sparse for its voiced span ([WordTimingEstimator.isSparse])
 * and gets placed from the phrase start, seconds before it was said. Recognizing shorter pieces
 * recovers the dropped words and pins the kept ones to the right half.
 *
 * A sparse phrase can also be speech over music, where splitting finds nothing new; the split
 * result is used only when it has more words, so that case costs a few extra recognitions and
 * changes nothing. [MAX_DEPTH] bounds the cost: a phrase is split into quarters at most.
 */
object SparseSplit {
    const val MAX_DEPTH = 2

    /** True when [text], recognized at split [depth], is sparse enough to try again in halves. */
    fun shouldSplit(text: String, voicedStartMs: Long, voicedEndMs: Long, depth: Int): Boolean =
        depth < MAX_DEPTH && WordTimingEstimator.isSparse(text, voicedStartMs, voicedEndMs)

    /** True when the pieces' texts recovered more words than the whole phrase's [wholeText]. */
    fun preferParts(wholeText: String, partTexts: List<String>): Boolean =
        partTexts.sumOf { WordTimingEstimator.tokenize(it).size } > WordTimingEstimator.tokenize(wholeText).size
}
