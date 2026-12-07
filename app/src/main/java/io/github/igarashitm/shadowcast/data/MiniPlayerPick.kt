package io.github.igarashitm.shadowcast.data

/**
 * What the mini player shows below the library, which is always there while something can play.
 *
 * The episode loaded in the player, until it has played to the end. Before anything is loaded (on
 * app start), and once the loaded episode ended with nothing after it, the bar offers what play
 * would resume, the same pick as a media button after a reboot ([PlaybackResumption]), paused at
 * its saved position. Offering it loads nothing: the player and transcription start only when the
 * user plays it or opens it ([loaded] is false until then). With nothing to offer there's no bar.
 *
 * After a hand-off (#70) the bar follows the other device, silently: while the loaded episode is
 * paused, an episode opened on another device ([last], with its synced open time) after this
 * device last opened or played the loaded one is offered instead, at its synced position. Once
 * another device marked the loaded episode played, only its open here counts, since finishing it
 * elsewhere is newer than listening to it here. While audio plays the bar never switches. Only the
 * bar changes: the loaded episode stays in the player (and in the full player, if that's on
 * screen) until the user plays or opens the offer.
 */
data class MiniPlayerPick(val episode: Episode, val positionMs: Long, val isPlaying: Boolean, val loaded: Boolean) {
    companion object {
        /**
         * [loaded] is the loaded episode as stored now (with what sync applied), [activeAt] when this
         * device last started or stopped playing it, and [last] the episode opened last on any device.
         */
        fun of(
            loaded: Episode?,
            ended: Boolean,
            positionMs: Long,
            isPlaying: Boolean,
            last: Episode?,
            upNext: List<Episode>,
            activeAt: Long = 0,
            playable: (Episode) -> Boolean,
        ): MiniPlayerPick? {
            if (loaded != null && !ended) {
                val elsewhere = openedElsewhere(loaded, isPlaying, activeAt, last, playable)
                    ?: return MiniPlayerPick(loaded, positionMs, isPlaying, loaded = true)
                return MiniPlayerPick(elsewhere.episode, elsewhere.startMs, isPlaying = false, loaded = false)
            }
            val resume = PlaybackResumption.of(last, upNext, playable) ?: return null
            return MiniPlayerPick(resume.episode, resume.startMs, isPlaying = false, loaded = false)
        }

        private fun openedElsewhere(
            loaded: Episode,
            isPlaying: Boolean,
            activeAt: Long,
            last: Episode?,
            playable: (Episode) -> Boolean,
        ): PlaybackResumption.Resume? {
            if (isPlaying || last == null || last.id == loaded.id) return null
            val openedAt = last.lastOpenedAt ?: return null
            val openedHere = loaded.lastOpenedAt ?: 0
            val since = if (loaded.playedAt != null) openedHere else maxOf(openedHere, activeAt)
            if (openedAt <= since) return null
            return PlaybackResumption.of(last, emptyList(), playable)
        }
    }
}
