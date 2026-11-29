package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.language.Sentences
import io.github.igarashitm.shadowcast.language.Words

/**
 * Times an untimed publisher transcript (#57) by the on-device recognition of the same audio:
 * the publisher's words are human-made and complete, the recognized ones carry the times.
 *
 * Rare trigrams anchor the two texts to each other ([TextAnchors]); between anchors, equal words
 * are matched in order, which picks up most of the rest. Each publisher word takes the time of its
 * matched recognized word, and the words recognition missed (Basic drops whole stretches) get
 * times interpolated between their matched neighbours, so they still appear in place. A long run
 * of recognized words with no publisher counterpart is speech the transcript lacks, an inserted
 * ad, and becomes an [AdSpan].
 *
 * The publisher's paragraphs become the phrases shown, split at sentence ends so the phrase loop
 * and shadowing get speakable pieces, with the paragraph's speaker.
 *
 * Japanese (#61) is anchored by characters ([TextUnits.CHARACTERS]), since words carry no spaces
 * and the recognizer and the publisher may cut them differently; the publisher's paragraphs are
 * cut into words by [Words], and sentences end at 。？！ outside quotations ([Sentences]).
 */
object UntimedAlignment {
    sealed interface Result {
        data class Timed(val segments: List<TranscriptSegment>, val ads: List<AdSpan>, val matchedShare: Double) :
            Result
        data class Failed(val reason: String) : Result
    }

    /** Fewer anchors than this are too little to place a whole transcript. */
    const val MIN_ANCHORS = 8

    /** Less than this share of the publisher's words matched means it isn't this audio's transcript. */
    const val MIN_MATCHED_SHARE = 0.3

    /** Recognized words in a row without publisher counterpart, against at most [AD_MAX_PUBLISHER_WORDS], make an ad. */
    const val AD_MIN_WORDS = 20
    const val AD_MAX_PUBLISHER_WORDS = 3

    /** Gaps between anchors up to this many words on each side are matched word by word. */
    private const val MAX_GAP = 400

    private const val MAX_PHRASE_WORDS = 30
    private const val WORD_MS = 300L
    private const val LAST_WORD_MS = 1_500L

    private data class Word(val text: String, val paragraph: Int)

    fun align(
        paragraphs: List<TranscriptParagraph>,
        recognized: List<TranscriptSegment>,
        language: String = Languages.ENGLISH,
    ): Result {
        val words = paragraphs.withIndex().flatMap { (p, paragraph) ->
            Words.split(paragraph.text, language).map { Word(it, p) }
        }
        val units = TextUnits.forLanguage(language)
        val reference = TextAnchors.tokens(words.map { TimedWord(it.text, 0) }, units)
        val index = TextAnchors.Index(reference)
        val hyp = TextAnchors.tokens(recognized.flatMap { it.words }.map { TimedWord(it.text, it.startMs) }, units)
        val chain = index.chain(hyp)
        if (chain.size < MIN_ANCHORS) {
            return Result.Failed("only ${chain.size} passages of the publisher's text matched the recognized speech")
        }
        val pairs = matchedPairs(reference, hyp, chain)
        val matchedShare = pairs.size.toDouble() / reference.size
        if (matchedShare < MIN_MATCHED_SHARE) {
            return Result.Failed(
                "only ${(matchedShare * 100).toInt()}% of the publisher's words matched the recognized speech",
            )
        }
        val times = wordTimes(words.size, reference, hyp, pairs)
        return Result.Timed(segments(paragraphs, words, times), ads(reference, hyp, pairs), matchedShare)
    }

    /** Reference to recognized token indices matched in order: anchors, then equal words between them. */
    private fun matchedPairs(
        reference: List<TextAnchors.Token>,
        hyp: List<TextAnchors.Token>,
        chain: List<TextAnchors.Anchor>,
    ): List<Pair<Int, Int>> {
        val fixed = mutableListOf<Pair<Int, Int>>()
        for (anchor in chain) {
            for (k in 0 until TextAnchors.N) {
                val r = anchor.ref + k
                val h = anchor.hyp + k
                val last = fixed.lastOrNull()
                if (last == null || (last.first < r && last.second < h)) fixed += r to h
            }
        }
        val pairs = mutableListOf<Pair<Int, Int>>()
        var prevR = -1
        var prevH = -1
        for ((r, h) in fixed + (reference.size to hyp.size)) {
            pairs += lcs(reference, prevR + 1, r, hyp, prevH + 1, h)
            if (r < reference.size) pairs += r to h
            prevR = r
            prevH = h
        }
        return pairs
    }

    /** Equal words matched in order within reference [r0, r1) and recognized [h0, h1), when the gap is small enough. */
    private fun lcs(
        reference: List<TextAnchors.Token>,
        r0: Int,
        r1: Int,
        hyp: List<TextAnchors.Token>,
        h0: Int,
        h1: Int,
    ): List<Pair<Int, Int>> {
        val n = r1 - r0
        val m = h1 - h0
        if (n <= 0 || m <= 0 || n > MAX_GAP || m > MAX_GAP) return emptyList()
        val table = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                table[i][j] = if (reference[r0 + i].text == hyp[h0 + j].text) {
                    table[i + 1][j + 1] + 1
                } else {
                    maxOf(table[i + 1][j], table[i][j + 1])
                }
            }
        }
        val out = mutableListOf<Pair<Int, Int>>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                reference[r0 + i].text == hyp[h0 + j].text -> {
                    out += (r0 + i) to (h0 + j)
                    i++
                    j++
                }

                table[i + 1][j] >= table[i][j + 1] -> i++

                else -> j++
            }
        }
        return out
    }

    /** A start time for every publisher word: matched ones from recognition, the rest interpolated, never decreasing. */
    private fun wordTimes(
        count: Int,
        reference: List<TextAnchors.Token>,
        hyp: List<TextAnchors.Token>,
        pairs: List<Pair<Int, Int>>,
    ): LongArray {
        val known = LongArray(count) { -1 }
        for ((r, h) in pairs) {
            val word = reference[r].word
            if (known[word] < 0) known[word] = hyp[h].startMs
        }
        val previous = IntArray(count)
        val next = IntArray(count)
        var last = -1
        for (i in 0 until count) {
            if (known[i] >= 0) last = i
            previous[i] = last
        }
        last = -1
        for (i in count - 1 downTo 0) {
            if (known[i] >= 0) last = i
            next[i] = last
        }
        val times = LongArray(count)
        for (i in 0 until count) {
            times[i] = when {
                known[i] >= 0 -> known[i]

                else -> {
                    val before = previous[i].takeIf { it >= 0 }
                    val after = next[i].takeIf { it >= 0 }
                    when {
                        before != null && after != null ->
                            known[before] + (known[after] - known[before]) * (i - before) / (after - before)

                        before != null -> known[before] + WORD_MS * (i - before)

                        after != null -> (known[after] - WORD_MS * (after - i)).coerceAtLeast(0)

                        else -> 0
                    }
                }
            }
        }
        for (i in 1 until count) times[i] = maxOf(times[i], times[i - 1])
        return times
    }

    /** Long runs of recognized speech the publisher's text doesn't have. */
    private fun ads(
        reference: List<TextAnchors.Token>,
        hyp: List<TextAnchors.Token>,
        pairs: List<Pair<Int, Int>>,
    ): List<AdSpan> {
        if (hyp.isEmpty()) return emptyList()
        val bounds = listOf(-1 to -1) + pairs + (reference.size to hyp.size)
        return bounds.zipWithNext().mapNotNull { (a, b) ->
            val hypRun = b.second - a.second - 1
            val refRun = b.first - a.first - 1
            if (hypRun < AD_MIN_WORDS || refRun > AD_MAX_PUBLISHER_WORDS) return@mapNotNull null
            val start = hyp[a.second + 1].startMs
            val end = if (b.second < hyp.size) hyp[b.second].startMs else hyp.last().startMs + LAST_WORD_MS
            AdSpan(start, end)
        }
    }

    /** The paragraphs as phrases: split at sentence ends into pieces of at most [MAX_PHRASE_WORDS] words. */
    private fun segments(
        paragraphs: List<TranscriptParagraph>,
        words: List<Word>,
        times: LongArray,
    ): List<TranscriptSegment> {
        val pieces = mutableListOf<List<Int>>()
        var current = mutableListOf<Int>()
        var depth = 0
        for ((i, word) in words.withIndex()) {
            if (current.isNotEmpty() && words[current.last()].paragraph != word.paragraph) {
                pieces += current
                current = mutableListOf()
                depth = 0
            }
            current += i
            depth = Sentences.depthAfter(depth, word.text)
            val sentenceEnd = Sentences.ends(word.text, depth)
            if ((sentenceEnd && current.size >= MAX_PHRASE_WORDS / 3) || current.size >= MAX_PHRASE_WORDS) {
                pieces += current
                current = mutableListOf()
            }
        }
        if (current.isNotEmpty()) pieces += current
        return pieces.mapIndexed { s, piece ->
            val start = times[piece.first()]
            val end = pieces.getOrNull(s + 1)?.let { times[it.first()] } ?: (times[piece.last()] + LAST_WORD_MS)
            TranscriptSegment(
                index = s,
                startMs = start,
                endMs = maxOf(end, start),
                words = piece.map { TranscriptWord(it, words[it].text, times[it], s) },
                speaker = paragraphs[words[piece.first()].paragraph].speaker,
            )
        }
    }
}
