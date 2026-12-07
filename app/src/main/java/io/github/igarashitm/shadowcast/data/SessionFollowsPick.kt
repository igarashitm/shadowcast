package io.github.igarashitm.shadowcast.data

/**
 * Play commands follow what the mini player shows (#70): once the bar offers another device's
 * episode instead of the paused one loaded here ([MiniPlayerPick]), the playback service puts that
 * episode into the media session, at its synced position and without loading its audio, so the
 * notification, the car display and every play command (car, headset, watch, notification, the
 * app's own buttons) agree with the bar.
 *
 * Never while audio plays, and never while the full player shows the loaded episode, so nothing
 * swaps under the user; with nothing loaded, playback resumption already plays the same pick
 * ([PlaybackResumption]).
 */
object SessionFollowsPick {
    /** The episode to put into the session instead of [loadedId], or null to leave it. */
    fun of(pick: MiniPlayerPick?, loadedId: String?, isPlaying: Boolean, playerOnScreen: Boolean): MiniPlayerPick? =
        pick?.takeIf { !it.loaded && loadedId != null && it.episode.id != loadedId && !isPlaying && !playerOnScreen }
}
