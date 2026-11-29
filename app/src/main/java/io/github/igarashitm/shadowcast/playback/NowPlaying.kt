package io.github.igarashitm.shadowcast.playback

import io.github.igarashitm.shadowcast.transcript.AdSpan
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * What the playback service needs to know about the open episode's transcript: its phrases in
 * audio time (the same ones the player shows, after the #56 sync), so the notification and headset
 * buttons can jump phrase by phrase and hands-free shadowing (#66) knows where phrases end; the ad
 * spans and whether the phrase loop is on. Updated by the player screen's view model as
 * transcription adds phrases; [episodeId] says which episode they belong to, so they aren't
 * applied to the next one before its transcript is there.
 */
class NowPlaying {
    val segments = MutableStateFlow<List<TranscriptSegment>>(emptyList())
    val episodeId = MutableStateFlow<String?>(null)
    val ads = MutableStateFlow<List<AdSpan>>(emptyList())
    val looping = MutableStateFlow(false)
}
