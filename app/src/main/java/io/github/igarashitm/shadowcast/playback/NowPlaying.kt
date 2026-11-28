package io.github.igarashitm.shadowcast.playback

import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * What the playback service needs to know about the open episode's transcript: its phrases, so the
 * notification and headset buttons can jump phrase by phrase. Updated by the player screen's view
 * model as transcription adds phrases.
 */
class NowPlaying {
    val segments = MutableStateFlow<List<TranscriptSegment>>(emptyList())
}
