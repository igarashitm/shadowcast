package io.github.igarashitm.shadowcast.transcript

/**
 * What the transcript list shows at a playback position: the phrase and word being spoken
 * ([activeSegment], [activeWord], -1 for none), the phrases already heard, shown dimmed (those
 * before [firstUnheard]), the phrase the list opens at ([openAt], -1 to wait) and whether it
 * follows playback ([follow]).
 *
 * While the highlight is held (a publisher transcript being synced has the publisher's times, not
 * this download's; a transcript shown as text only has none) nothing is marked, dimmed or
 * followed, and the list doesn't open at a position its times can't place.
 */
data class TranscriptView(
    val activeSegment: Int,
    val activeWord: Int,
    val firstUnheard: Int,
    val openAt: Int,
    val follow: Boolean,
) {
    companion object {
        /**
         * The view at [positionMs]. [playing] and not [selecting] (a selection being made for a
         * lookup stays put) makes the list follow; [hold] is the held highlight above.
         */
        fun of(
            segments: List<TranscriptSegment>,
            words: List<TranscriptWord>,
            positionMs: Long,
            playing: Boolean,
            selecting: Boolean,
            hold: Boolean,
        ): TranscriptView {
            val activeSegment = activeSegmentIndex(segments, positionMs)
                .takeIf { !hold && it >= 0 && positionMs < segments[it].endMs } ?: -1
            val activeWord = activeWordIndex(words, positionMs)
                .takeIf { it >= 0 && words[it].segmentIndex == activeSegment } ?: -1
            return TranscriptView(
                activeSegment = activeSegment,
                activeWord = activeWord,
                firstUnheard = firstUnheardPhrase(segments, positionMs, hold),
                openAt = if (hold) -1 else phraseToShow(segments, positionMs),
                follow = playing && !selecting && !hold,
            )
        }
    }
}
