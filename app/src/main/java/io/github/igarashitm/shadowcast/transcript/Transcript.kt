package io.github.igarashitm.shadowcast.transcript

/**
 * One recognized word and where it starts in the audio.
 *
 * [index] is the word's position in the whole transcript; [segmentIndex] points at the
 * [TranscriptSegment] (phrase) it belongs to.
 */
data class TranscriptWord(
    val index: Int,
    val text: String,
    val startMs: Long,
    val segmentIndex: Int,
)

/** A phrase between pauses. [startMs] comes from the audio itself, so it is exact. */
data class TranscriptSegment(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val words: List<TranscriptWord>,
)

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
