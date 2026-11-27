package io.github.igarashitm.shadowcast.transcript

/**
 * One recognized word and where it starts in the audio.
 *
 * ML Kit's word timing only reports a start timestamp per word, so the end of a word
 * is implicitly the start of the next one.
 */
data class TranscriptWord(
    val index: Int,
    val text: String,
    val startMs: Long,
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
