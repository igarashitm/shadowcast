package io.github.igarashitm.shadowcast.playback

import io.github.igarashitm.shadowcast.data.SyncedPosition
import io.github.igarashitm.shadowcast.transcript.PhraseSourcing
import io.github.igarashitm.shadowcast.transcript.PlayingPhrases
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The playing episode's phrases for the playback service: phrase buttons and hands-free
 * shadowing (#66). Two sources, one answer ([phrases]): the player screen's view model hands over
 * what it shows ([view], in audio time after the #56 sync, and fresher during transcription), and
 * the service reads the store itself ([stored], [StoredPhrases]), so phrases are there with the
 * screen off, through Up Next and from Android Auto, with no view model at all.
 */
class NowPlaying {
    val view = MutableStateFlow<PlayingPhrases?>(null)

    /** The episode in the player (playing or paused). */
    val loadedId = MutableStateFlow<String?>(null)

    /** Whether it plays, when a sync leaves its position alone (#70). */
    val isPlaying = MutableStateFlow(false)

    /**
     * A newer position a sync applied to the loaded episode, for the service to seek the paused
     * player there and the player screen to show it ([io.github.igarashitm.shadowcast.data.SessionFollowsPosition]).
     */
    val syncedPosition = MutableSharedFlow<SyncedPosition>(extraBufferCapacity = 1)
    val stored = MutableStateFlow<PlayingPhrases?>(null)

    /**
     * When playback here last started or stopped, which another device's open must be newer than
     * for the mini player and the session to follow it ([io.github.igarashitm.shadowcast.data.MiniPlayerPick]).
     */
    val playingChangedAt = MutableStateFlow(0L)

    /** The full player is on screen with the loaded episode, so the session must not swap it (#70). */
    val playerOnScreen = MutableStateFlow(false)

    /** The phrase loop is on in the player (#66: it takes precedence over Pause to repeat). */
    val looping = MutableStateFlow(false)

    /** Pause to repeat (#66) has paused after a phrase and will go on by itself. */
    val repeatGap = MutableStateFlow(false)

    fun phrases(playingId: String?): PlayingPhrases? = PhraseSourcing.merge(playingId, view.value, stored.value)
}
