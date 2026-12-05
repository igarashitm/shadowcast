package io.github.igarashitm.shadowcast.transcript

/**
 * One recognized word and where it starts in the audio.
 *
 * [index] is the word's position in the whole transcript; [segmentIndex] points at the
 * [TranscriptSegment] (phrase) it belongs to.
 */
data class TranscriptWord(val index: Int, val text: String, val startMs: Long, val segmentIndex: Int)

/**
 * A phrase between pauses. [startMs] comes from the audio itself, so it is exact. [speaker] is who
 * says it, when the transcript knows (publisher transcripts often do).
 */
data class TranscriptSegment(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val words: List<TranscriptWord>,
    val speaker: String? = null,
)

/** True when [segments] at [index] starts a new speaker's turn, so the transcript shows the name. */
fun startsSpeakerTurn(segments: List<TranscriptSegment>, index: Int): Boolean {
    val speaker = segments[index].speaker ?: return false
    return speaker != segments.getOrNull(index - 1)?.speaker
}

/** [segments] with speakers renamed by [mapping] (old label → new), all at once. */
fun relabelSpeakers(segments: List<TranscriptSegment>, mapping: Map<String, String>): List<TranscriptSegment> =
    if (mapping.isEmpty()) {
        segments
    } else {
        segments.map { s ->
            s.speaker?.let { mapping[it] }?.let { s.copy(speaker = it) }
                ?: s
        }
    }

/** [segments] with every [from] speaker renamed to [to] (blank names are ignored). */
fun renameSpeaker(segments: List<TranscriptSegment>, from: String, to: String): List<TranscriptSegment> {
    val name = to.trim()
    if (name.isEmpty() || name == from) return segments
    return segments.map { if (it.speaker == from) it.copy(speaker = name) else it }
}

/**
 * Returns the index of the word being spoken at [positionMs]: the last word whose
 * [TranscriptWord.startMs] is at or before the position. Returns -1 before the first word.
 *
 * [words] must be sorted by startMs. Binary search keeps this cheap for hour-long episodes
 * even when called every ~50 ms during playback.
 */
fun activeWordIndex(words: List<TranscriptWord>, positionMs: Long): Int {
    var low = 0
    var high = words.size - 1
    var result = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (words[mid].startMs <= positionMs) {
            result = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return result
}

/**
 * The first phrase not yet heard (#80): phrases before it are dimmed in the transcript. It is the
 * phrase the playhead is in or last passed, so a gap between phrases (music) dims nothing new, a
 * jump back un-dims what follows, and before playback (or while [hold], when the times can't be
 * trusted) it's 0: nothing is dimmed. Derived from the position, never stored.
 */
fun firstUnheardPhrase(segments: List<TranscriptSegment>, positionMs: Long, hold: Boolean = false): Int =
    if (hold || positionMs <= 0) 0 else activeSegmentIndex(segments, positionMs).coerceAtLeast(0)

/**
 * The phrase the transcript opens at for a saved [positionMs]: the one playing there, or in a gap
 * between phrases (a pause, music) the last one before it, so the listener sees where they left
 * off; the first phrase before any has started; -1 when there are no phrases yet.
 */
fun phraseToShow(segments: List<TranscriptSegment>, positionMs: Long): Int =
    if (segments.isEmpty()) -1 else activeSegmentIndex(segments, positionMs).coerceAtLeast(0)

/** Whether the phrase at [index] has been heard, given [firstUnheardPhrase]. */
fun isHeard(index: Int, firstUnheard: Int): Boolean = index < firstUnheard

/** Index of the segment containing [positionMs] (the last one starting at or before it), or -1. */
fun activeSegmentIndex(segments: List<TranscriptSegment>, positionMs: Long): Int {
    var low = 0
    var high = segments.size - 1
    var result = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (segments[mid].startMs <= positionMs) {
            result = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return result
}
