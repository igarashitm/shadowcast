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

    /**
     * The audio span to play for [words] (one selection, in order) in [segments]. With measured
     * [times] it's the words themselves ([span]). Estimated ones can be off by seconds when the
     * phrase has music in it, so the whole phrase plays, or all the phrases the selection covers;
     * when that is longer than [MAX_CLIP_MS], the part of it around where the words should be.
     */
    fun clip(words: List<TranscriptWord>, segments: List<TranscriptSegment>, times: WordTimes): LongRange? {
        val first = words.firstOrNull() ?: return null
        val last = words.last()
        val end = endOf(last, segments)
        val from = segmentOf(first, segments)
        val to = segmentOf(last, segments)
        if (times == WordTimes.MEASURED || from == null || to == null) return span(first, end)
        val start = from.startMs
        if (to.endMs - start <= MAX_CLIP_MS) return (start - PADDING_MS).coerceAtLeast(0)..to.endMs + PADDING_MS
        val centred = first.startMs - ((MAX_CLIP_MS - (end - first.startMs)) / 2).coerceAtLeast(0)
        val clipStart = centred.coerceIn(start, to.endMs - MAX_CLIP_MS)
        return clipStart..clipStart + MAX_CLIP_MS
    }

    /** From [first]'s start to [endMs], padded on both sides. */
    private fun span(first: TranscriptWord, endMs: Long): LongRange {
        val start = (first.startMs - PADDING_MS).coerceAtLeast(0)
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
