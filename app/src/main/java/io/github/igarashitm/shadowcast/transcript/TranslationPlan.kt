package io.github.igarashitm.shadowcast.transcript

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

    /** The text sent for translation: the phrase's words joined back into a sentence ([separator] "" for Japanese). */
    fun text(segment: TranscriptSegment, separator: String = " "): String =
        segment.words.joinToString(separator) { it.text }
}
