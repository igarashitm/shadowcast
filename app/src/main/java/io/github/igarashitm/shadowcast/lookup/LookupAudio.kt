package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.dictionary.DictionaryPackInfo
import io.github.igarashitm.shadowcast.dictionary.DictionaryPacks
import io.github.igarashitm.shadowcast.dictionary.DictionaryRouting
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import io.github.igarashitm.shadowcast.transcript.WordTimes

/**
 * Hearing a looked-up expression (#65): as said in the episode ([clip]), and in a standard voice
 * for short selections ([speakable]).
 */
object LookupAudio {
    /** Audio before and after the words, so their first and last sounds aren't cut. */
    const val PADDING_MS = 100L

    /** Longest stretch "As said here" plays; a selection is a few words. */
    const val MAX_CLIP_MS = 8_000L

    /** Words up to which a standard voice is offered (#65: one or two). */
    const val MAX_SPOKEN_WORDS = 2

    /** How long "As said here" plays when it can't tell exactly where the words are. */
    const val WINDOW_MS = 4_000L

    /**
     * How much of [WINDOW_MS] is before the estimated start. Provisional: too few estimates have been
     * compared with measured times to say which way they are usually off, or by how much.
     */
    const val WINDOW_LEAD_MS = 500L

    /** How far before a phrase's estimated first word its audio is searched. */
    private const val MAX_EARLIER_MS = 3_000L

    /** Words of the phrases next to the selection's that help to match it. */
    private const val CONTEXT_WORDS = 4

    /**
     * The audio span to play for [words] (one selection, in order) in [segments]. With measured
     * [times] it's the words themselves. Estimated ones can be off by seconds, so [ClipFinder]
     * looks for the words first ([search]), and this is what plays when it can't find them:
     * [WINDOW_MS] around the estimate, or a longer selection as a whole, within its phrases.
     */
    fun clip(words: List<TranscriptWord>, segments: List<TranscriptSegment>, times: WordTimes): LongRange? {
        val first = words.firstOrNull() ?: return null
        val last = words.last()
        val end = endOf(last, segments)
        val from = segmentOf(first, segments)
        val to = segmentOf(last, segments)
        if (times == WordTimes.MEASURED || from == null || to == null) return padded(first.startMs, end)
        val whole = WINDOW_LEAD_MS + (end - first.startMs) + PADDING_MS
        val length = whole.coerceIn(WINDOW_MS, MAX_CLIP_MS)
        val start = minOf(first.startMs - WINDOW_LEAD_MS, to.endMs - length).coerceAtLeast(from.startMs)
        return start..minOf(start + length, maxOf(to.endMs, start))
    }

    /** What [ClipFinder] needs to find [selection] (word indexes into [words]); null when its phrases are unknown. */
    fun search(
        selection: IntRange,
        words: List<TranscriptWord>,
        segments: List<TranscriptSegment>,
        language: String,
    ): ClipSearch? {
        val first = words[selection.first]
        val from = segmentOf(first, segments) ?: return null
        val to = segmentOf(words[selection.last], segments) ?: return null
        var phraseFirst = selection.first
        while (phraseFirst > 0 && words[phraseFirst - 1].segmentIndex == from.index) phraseFirst--
        var phraseLast = selection.last
        while (phraseLast < words.lastIndex && words[phraseLast + 1].segmentIndex == to.index) phraseLast++
        val start = (phraseFirst - CONTEXT_WORDS).coerceAtLeast(0)
        val end = (phraseLast + CONTEXT_WORDS).coerceAtMost(words.lastIndex)
        return ClipSearch(
            words.subList(start, end + 1).map { it.text },
            selected = selection.first - start..selection.last - start,
            phrase = phraseFirst - start..phraseLast - start,
            fromMs = phraseStart(from, segments),
            toMs = to.endMs,
            estimatedMs = first.startMs,
            language = language,
        )
    }

    /**
     * Where [segment]'s audio may start: a phrase is saved from its first word on, which is itself
     * an estimate, so the pause before it, after the previous phrase, may already have its words.
     */
    private fun phraseStart(segment: TranscriptSegment, segments: List<TranscriptSegment>): Long {
        val previousEnd = segments.getOrNull(segment.index - 1)?.endMs ?: 0L
        return minOf(segment.startMs, maxOf(previousEnd, segment.startMs - MAX_EARLIER_MS))
    }

    /** The words from [startMs] to [endMs], padded on both sides. */
    fun padded(startMs: Long, endMs: Long): LongRange {
        val start = (startMs - PADDING_MS).coerceAtLeast(0)
        return start..minOf(endMs + PADDING_MS, start + MAX_CLIP_MS)
    }

    /** Where [word] ends: where the next one starts, or its phrase ends. */
    private fun endOf(word: TranscriptWord, segments: List<TranscriptSegment>): Long {
        val segment = segmentOf(word, segments)
        val next = segment?.words?.firstOrNull { it.index == word.index + 1 }?.startMs
        return next ?: segment?.endMs ?: (word.startMs + MAX_CLIP_MS)
    }

    private fun segmentOf(word: TranscriptWord, segments: List<TranscriptSegment>): TranscriptSegment? =
        segments.getOrNull(word.segmentIndex)?.takeIf { it.index == word.segmentIndex }
            ?: segments.firstOrNull { it.index == word.segmentIndex }

    fun speakable(wordCount: Int): Boolean = wordCount in 1..MAX_SPOKEN_WORDS
}

/**
 * Which dictionary pack to offer at a lookup (#50, #65): the one a lookup in these languages would
 * use, when it isn't installed yet, on every device, as pronunciations, readings and exact senses
 * help with Gemini Nano too. An installed pack whose definitions would only be machine-translated
 * doesn't stand in for a dictionary written in the lookup language (#82), so that one is still
 * offered.
 */
object DictionaryOffer {
    fun packFor(source: String, answer: String, installed: Set<String>): DictionaryPackInfo? {
        val all = DictionaryPacks.ALL.map { it.id }.toSet()
        val wanted = DictionaryRouting.route(source, answer, all)?.packId ?: return null
        if (wanted in installed) return null
        if (DictionaryRouting.routes(source, answer, installed).any { !it.translateGlosses }) return null
        return DictionaryPacks.of(wanted)
    }

    /**
     * The bilingual packs to offer once when the user chooses [answer] as the lookup language for
     * content in [contentLanguages] (#82): one per language with a pack into [answer] that isn't
     * installed and wasn't [declined]. Same-language dictionaries are left to the lookup card.
     */
    fun packsForChoice(
        answer: String,
        contentLanguages: Collection<String>,
        installed: Set<String>,
        declined: Set<String>,
    ): List<DictionaryPackInfo> = contentLanguages.distinct().filter { it != answer }
        .mapNotNull { DictionaryPacks.of(DictionaryRouting.id(it, answer)) }
        .filter { it.id !in installed && it.id !in declined }
}
