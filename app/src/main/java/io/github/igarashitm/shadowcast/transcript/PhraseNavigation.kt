package io.github.igarashitm.shadowcast.transcript

/**
 * Phrase-by-phrase navigation used by the player screen and the media notification, so the
 * buttons behave the same everywhere. Both return the segment to go to, or null to stay.
 */
object PhraseNavigation {
    /** Within this much of a phrase's start, "previous" goes to the phrase before instead of restarting it. */
    const val RESTART_WINDOW_MS = 1_000L

    /** Back to the start of the current phrase, or to the previous one when already near its start. */
    fun previous(segments: List<TranscriptSegment>, positionMs: Long): Int? {
        val i = activeSegmentIndex(segments, positionMs)
        if (i < 0) return null
        return if (positionMs - segments[i].startMs > RESTART_WINDOW_MS || i == 0) i else i - 1
    }

    /** The phrase playing at [positionMs], to repeat it (#48), or null between phrases. */
    fun current(segments: List<TranscriptSegment>, positionMs: Long): Int? =
        activeSegmentIndex(segments, positionMs).takeIf { it >= 0 }

    fun next(segments: List<TranscriptSegment>, positionMs: Long): Int? {
        val i = activeSegmentIndex(segments, positionMs)
        return (i + 1).takeIf { it < segments.size }
    }
}
