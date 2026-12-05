package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.dictionary.DictionaryPackInfo
import io.github.igarashitm.shadowcast.dictionary.DictionaryPacks
import io.github.igarashitm.shadowcast.dictionary.DictionaryRouting
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptWord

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
     * The audio span of [words] (one selection, in order) in [segments]: from the first word's
     * start to where the word after the last one starts (or its phrase ends), padded on both
     * sides. Word starts are measured with Parakeet and estimated with ML Kit, so the span is
     * exact or approximate accordingly.
     */
    fun clip(words: List<TranscriptWord>, segments: List<TranscriptSegment>): LongRange? {
        val first = words.firstOrNull() ?: return null
        val last = words.last()
        val segment = segments.getOrNull(last.segmentIndex)?.takeIf { it.index == last.segmentIndex }
            ?: segments.firstOrNull { it.index == last.segmentIndex }
        val next = segment?.words?.firstOrNull { it.index == last.index + 1 }?.startMs
        val end = next ?: segment?.endMs ?: (last.startMs + MAX_CLIP_MS)
        val start = (first.startMs - PADDING_MS).coerceAtLeast(0)
        return start..minOf(end + PADDING_MS, start + MAX_CLIP_MS)
    }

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
