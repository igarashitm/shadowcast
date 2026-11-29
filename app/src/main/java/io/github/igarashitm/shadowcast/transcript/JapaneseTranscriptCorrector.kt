package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.language.JapaneseMorphemes
import io.github.igarashitm.shadowcast.language.JapaneseSound

/**
 * Corrects recognized Japanese against the episode's untimed publisher transcript (#63), as
 * [TranscriptCorrector] does for English (#45, #57). Japanese has no spaces, so the texts are
 * anchored by rare character trigrams ([TextAnchors] in [TextUnits.CHARACTERS]). Between two
 * anchors, where both gaps are the same length and short ([MAX_GAP] characters), the recognized
 * characters are replaced one for one by the publisher's, but only when the two read the same
 * (Kuromoji, in hiragana, voicing aside: [JapaneseSound]): that is a homophone the recognizer wrote in other kanji or in kana
 * (宮側 or みやがわ for 宮川), not a different word. Gaps with digits or punctuation are left alone,
 * as publishers write numbers and marks their own way. Word times and indices are kept.
 */
object JapaneseTranscriptCorrector {
    const val MAX_GAP = 6

    private data class Spot(val segment: Int, val word: Int, val offset: Int)

    fun correct(
        segments: List<TranscriptSegment>,
        paragraphs: List<TranscriptParagraph>,
    ): Pair<List<TranscriptSegment>, List<TranscriptCorrector.Change>> {
        val ref = paragraphs.joinToString("") { it.text }
        val spots = ArrayList<Spot>()
        val hyp = StringBuilder()
        for ((s, segment) in segments.withIndex()) {
            for ((w, word) in segment.words.withIndex()) {
                for (o in word.text.indices) spots += Spot(s, w, o)
                hyp.append(word.text)
            }
        }
        val refTokens = TextAnchors.tokens(ref.map { TimedWord(it.toString(), 0) }, TextUnits.CHARACTERS)
        val hypTokens = TextAnchors.tokens(hyp.map { TimedWord(it.toString(), 0) }, TextUnits.CHARACTERS)
        val chain = TextAnchors.Index(refTokens).chain(hypTokens)
        if (chain.isEmpty()) return segments to emptyList()

        val replaced = HashMap<Int, Char>()
        val changes = ArrayList<TranscriptCorrector.Change>()
        for ((a, b) in chain.zipWithNext()) {
            val refFrom = refTokens[a.ref + TextAnchors.N - 1].word + 1
            val refTo = refTokens[b.ref].word
            val hypFrom = hypTokens[a.hyp + TextAnchors.N - 1].word + 1
            val hypTo = hypTokens[b.hyp].word
            val length = refTo - refFrom
            if (length <= 0 || length != hypTo - hypFrom || length > MAX_GAP) continue
            val heard = hyp.substring(hypFrom, hypTo)
            val right = ref.substring(refFrom, refTo)
            val context = contextOf(hyp, hypFrom, hypTo, ref, refFrom, refTo, heard, right) ?: continue
            for (k in 0 until length) replaced[hypFrom + k] = right[k]
            changes += TranscriptCorrector.Change(context.first, context.second)
        }
        if (replaced.isEmpty()) return segments to emptyList()
        val texts = segments.map { segment -> segment.words.map { StringBuilder(it.text) } }
        for ((i, c) in replaced) {
            val spot = spots[i]
            texts[spot.segment][spot.word].setCharAt(spot.offset, c)
        }
        return segments.mapIndexed { s, segment ->
            segment.copy(words = segment.words.mapIndexed { w, word -> word.copy(text = texts[s][w].toString()) })
        } to changes
    }

    /**
     * The gap with up to [CONTEXT] shared characters around it, as heard and as published, when the
     * two read the same; null otherwise. A gap alone is often one character, whose reading changes
     * with its neighbours (側 alone is そく or がわ, 川 alone かわ, but 宮側 and 宮川 are both
     * みやがわ), so the shortest context in which the readings agree decides.
     */
    private fun contextOf(
        hyp: CharSequence,
        hypFrom: Int,
        hypTo: Int,
        ref: String,
        refFrom: Int,
        refTo: Int,
        heard: String,
        right: String,
    ): Pair<String, String>? {
        if (heard == right || (heard + right).any { !it.isLetter() }) return null
        for (left in 0..CONTEXT) {
            for (after in 0..CONTEXT) {
                if (hypFrom - left < 0 || refFrom - left < 0 || hypTo + after > hyp.length ||
                    refTo + after > ref.length
                ) {
                    continue
                }
                val a = hyp.substring(hypFrom - left, hypTo + after)
                val b = ref.substring(refFrom - left, refTo + after)
                if (a.substring(0, left) != b.substring(0, left) || a.takeLast(after) != b.takeLast(after)) continue
                if (a.any { !it.isLetter() } || b.any { !it.isLetter() }) continue
                val ra = reading(a) ?: continue
                if (ra == reading(b)) return a to b
            }
        }
        return null
    }

    private const val CONTEXT = 2

    private fun reading(text: String): String? {
        val morphemes = JapaneseMorphemes.of(text)
        if (morphemes.any { it.reading == null }) return null
        return JapaneseSound.unvoiced(morphemes.joinToString("") { requireNotNull(it.reading) })
    }
}
