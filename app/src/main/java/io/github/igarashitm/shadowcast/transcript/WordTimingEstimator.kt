package io.github.igarashitm.shadowcast.transcript

/** A partial recognition result: when it arrived and how many words had been recognized so far. */
data class RecognitionProgress(
    /** Milliseconds since the recognizer's first response for this phrase. */
    val atMs: Long,
    /** Total words recognized so far in this phrase (finalized plus current partial). */
    val wordCount: Int,
)

/** Where partial results say word [wordIndex] starts, already corrected for the recognizer's lag. */
data class Checkpoint(val wordIndex: Int, val ms: Long)

/** A checkpoint taken as a new start: word [wordIndex] starts at [ms]; the length-based spread had it at [spreadMs]. */
data class Anchor(val wordIndex: Int, val ms: Long, val spreadMs: Long)

/** Word start times for a phrase, and the anchors that moved them. */
data class TimingEstimate(val words: List<Pair<String, Long>>, val anchors: List<Anchor>)

/**
 * Estimates per-word start times inside a phrase, since ML Kit gives no timestamps in ONE_SHOT mode.
 *
 * Words are spread over the phrase's voiced span by length ([estimate]). The voiced span comes from
 * the energy-based detector, which is accurate for speech but counts music as speech too. Partial
 * results show roughly when each word was heard ([checkpoints]); a word that shows up more than
 * [GAP_THRESHOLD_MS] after where the spread puts it means music before it (a lead-in, or an
 * intermission bed in the middle of a phrase), so it becomes an anchor: words from there on start
 * at the checkpoint, and the words before it keep only the time they need, leaving the music
 * unhighlighted. The threshold keeps the recognizer's ±0.5 s lag noise from moving ordinary speech.
 *
 * Words never get more time than a slow speaker would need ([isSparse]): a few words in a long
 * voiced span mean the rest is music, and spreading them over all of it would move the highlight
 * through the music. Errors stay inside the phrase: every phrase starts at its measured time.
 */
object WordTimingEstimator {
    /** A word this much later than the length-based spread, once corrected for lag, follows a gap. */
    const val GAP_THRESHOLD_MS = 1_200L

    /** Energy gating misses the soft onset of the first word; start a little earlier. */
    private const val ONSET_PAD_MS = 80L
    private const val PER_WORD_WEIGHT = 2

    /** Fewer partials than this carry too little timing information. */
    private const val MIN_PROGRESS_POINTS = 3

    /** Milliseconds per length-weight unit at a slow speaking rate: ~770 ms for a 5-letter word. */
    private const val MAX_MS_PER_WEIGHT = 110L

    /** An anchor never pushes the remaining words closer than this to the end of the speech. */
    private const val MIN_SPEECH_MS = 800L

    fun tokenize(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotBlank() }

    /**
     * Start times for the words of [text] within [voicedStartMs]..[voicedEndMs], spread by length
     * and moved to [checkpoints] that show a gap (see the class description).
     */
    fun estimate(
        text: String,
        phraseStartMs: Long,
        voicedStartMs: Long,
        voicedEndMs: Long,
        checkpoints: List<Checkpoint> = emptyList(),
    ): TimingEstimate {
        val tokens = tokenize(text)
        if (tokens.isEmpty()) return TimingEstimate(emptyList(), emptyList())
        val end = voicedEndMs.coerceAtLeast(voicedStartMs)
        val times = LongArray(tokens.size)
        layOut(tokens, times, 0, tokens.size, voicedStartMs, end)

        val anchors = mutableListOf<Anchor>()
        var anchorIndex = 0
        var anchorMs = voicedStartMs
        for (checkpoint in checkpoints) {
            val index = checkpoint.wordIndex
            if (index >= tokens.size || index < anchorIndex || (index == anchorIndex && anchors.isNotEmpty())) continue
            val latest = end - minOf(MIN_SPEECH_MS, maxSpeechMs(tokens.subList(index, tokens.size)))
            val ms = checkpoint.ms.coerceIn(anchorMs, latest.coerceAtLeast(anchorMs))
            val spreadMs = times[index]
            if (ms - spreadMs <= GAP_THRESHOLD_MS) continue
            anchors += Anchor(index, ms, spreadMs)
            layOut(tokens, times, anchorIndex, index, anchorMs, ms)
            layOut(tokens, times, index, tokens.size, ms, end)
            anchorIndex = index
            anchorMs = ms
        }
        times[0] = (times[0] - ONSET_PAD_MS).coerceAtLeast(phraseStartMs)
        return TimingEstimate(tokens.zip(times.toList()), anchors)
    }

    /** True when [text] needs less time than [voicedStartMs]..[voicedEndMs] even when spoken slowly. */
    fun isSparse(text: String, voicedStartMs: Long, voicedEndMs: Long): Boolean {
        val tokens = tokenize(text)
        return tokens.isNotEmpty() && voicedEndMs - voicedStartMs > maxSpeechMs(tokens)
    }

    /**
     * When each word was first heard according to partial results: every rise in the word count
     * marks where the first new word starts. The recognizer works through the audio at a steady pace,
     * so arrival time maps onto audio time; [lagMs] (from [OnsetCalibrator]) corrects for partials
     * arriving after the words they contain. Times never decrease. Empty with too few partials.
     *
     * [processingMs] is the time from the first to the last response, spanning the audio sent,
     * [audioStartMs]..[audioEndMs], including any silence padding.
     */
    fun checkpoints(
        progress: List<RecognitionProgress>,
        processingMs: Long,
        audioStartMs: Long,
        audioEndMs: Long,
        lagMs: Long,
    ): List<Checkpoint> {
        if (processingMs <= 0 || progress.size < MIN_PROGRESS_POINTS) return emptyList()
        val result = mutableListOf<Checkpoint>()
        var heard = 0
        for (point in progress.sortedBy { it.atMs }) {
            if (point.wordCount <= heard) continue
            val ms =
                audioStartMs + ((audioEndMs - audioStartMs) * (point.atMs.toDouble() / processingMs)).toLong() - lagMs
            result += Checkpoint(heard, maxOf(ms, result.lastOrNull()?.ms ?: ms))
            heard = point.wordCount
        }
        return result
    }

    /**
     * Where the first word sits in the audio according to when it first appeared in partial results.
     * Not corrected for the recognizer's latency: this is what [OnsetCalibrator] learns the lag from.
     *
     * [processingMs] is the time from the first to the last response, spanning the phrase's whole
     * audio, [phraseStartMs]..[phraseEndMs] (including any silence padding sent with it, which the
     * caller clamps away). Returns null with too few partials.
     */
    fun firstWordFromProgress(
        progress: List<RecognitionProgress>,
        processingMs: Long,
        phraseStartMs: Long,
        phraseEndMs: Long,
    ): Long? {
        if (processingMs <= 0 || progress.size < MIN_PROGRESS_POINTS) return null
        val first = progress.filter { it.wordCount > 0 }.minByOrNull { it.atMs } ?: return null
        val fraction = first.atMs.toDouble() / processingMs
        return phraseStartMs + ((phraseEndMs - phraseStartMs) * fraction).toLong()
    }

    /**
     * Fills [times] for words [from] until [to] over [startMs]..[endMs] by length, packed at the start
     * when the span is longer than a slow speaker would need.
     */
    private fun layOut(tokens: List<String>, times: LongArray, from: Int, to: Int, startMs: Long, endMs: Long) {
        if (from >= to) return
        val words = tokens.subList(from, to)
        val shared = shareByLength(words, startMs, minOf(endMs, startMs + maxSpeechMs(words)))
        shared.copyInto(times, destinationOffset = from)
    }

    private fun maxSpeechMs(tokens: List<String>): Long = tokens.sumOf { weight(it) } * MAX_MS_PER_WEIGHT

    private fun weight(token: String): Int = token.count { it.isLetterOrDigit() } + PER_WORD_WEIGHT

    /** Start times for [tokens] spread over [startMs]..[endMs] in proportion to word length. */
    private fun shareByLength(tokens: List<String>, startMs: Long, endMs: Long): LongArray {
        val weights = tokens.map { weight(it) }
        val total = weights.sum().toDouble()
        val span = (endMs - startMs).coerceAtLeast(1)
        var cumulative = 0
        return LongArray(tokens.size) { i ->
            val start = startMs + (span * (cumulative / total)).toLong()
            cumulative += weights[i]
            start
        }
    }
}
