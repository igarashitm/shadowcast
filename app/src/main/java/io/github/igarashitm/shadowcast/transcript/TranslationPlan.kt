package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.language.Words

/**
 * Order in which a transcript is translated: from the phrase being played onwards, so what the
 * listener is about to hear is ready first, then the earlier phrases. Phrases without words are
 * never translated.
 */
object TranslationPlan {
    /**
     * The [TranscriptSegment.index] to translate next, or null when every phrase with words is in
     * [done]. [fromIndex] is the position in [segments] of the phrase being played.
     */
    fun next(segments: List<TranscriptSegment>, done: Set<Int>, fromIndex: Int): Int? {
        val start = fromIndex.coerceIn(0, maxOf(segments.size - 1, 0))
        val ahead = (start until segments.size).asSequence()
        val before = (0 until start).asSequence()
        return (ahead + before).map { segments[it] }
            .firstOrNull { it.index !in done && it.words.isNotEmpty() }
            ?.index
    }

    /** The phrase's words joined back into a sentence ([separator] "" for Japanese). */
    fun text(segment: TranscriptSegment, separator: String = " "): String =
        segment.words.joinToString(separator) { it.text }

    /**
     * What the translator gets for [segment] of a transcript in [language]: its text with spoken
     * fillers cleaned ([SpokenCleanup], #86); the transcript shown stays as spoken. Japanese
     * tokenizes, so call it off the main thread.
     */
    fun input(segment: TranscriptSegment, language: String): String =
        SpokenCleanup.forTranslation(text(segment, Words.separator(language)), language)

    /**
     * The Debug screen's "Translation input" report (#86): how many of [segments] (in [language])
     * the cleanup changes, and the before and after of the first [examples]. It's podcast text, so
     * it only goes to the local debug log.
     */
    fun inputReport(segments: List<TranscriptSegment>, language: String, examples: Int = 5): String {
        val changed = segments.filter { it.words.isNotEmpty() }
            .map { text(it, Words.separator(language)) to input(it, language) }
            .filter { (before, after) -> before != after }
        val spoken = segments.count { it.words.isNotEmpty() }
        return buildString {
            append("Translation input: ${changed.size} of $spoken phrases cleaned before translating")
            for ((before, after) in changed.take(examples)) {
                append("\n  before: ").append(before)
                append("\n  after:  ").append(after)
            }
        }
    }
}
