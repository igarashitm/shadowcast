package io.github.igarashitm.shadowcast.data

/**
 * What the mini player shows below the library, which is always there while something can play.
 *
 * The episode loaded in the player, until it has played to the end. Before anything is loaded (on
 * app start), and once the loaded episode ended with nothing after it, the bar offers what play
 * would resume, the same pick as a media button after a reboot ([PlaybackResumption]), paused at
 * its saved position. Offering it loads nothing: the player and transcription start only when the
 * user plays it or opens it ([loaded] is false until then). With nothing to offer there's no bar.
 */
data class MiniPlayerPick(val episode: Episode, val positionMs: Long, val isPlaying: Boolean, val loaded: Boolean) {
    companion object {
        fun of(
            loaded: Episode?,
            ended: Boolean,
            positionMs: Long,
            isPlaying: Boolean,
            last: Episode?,
            upNext: List<Episode>,
            playable: (Episode) -> Boolean,
        ): MiniPlayerPick? {
            if (loaded != null && !ended) return MiniPlayerPick(loaded, positionMs, isPlaying, loaded = true)
            val resume = PlaybackResumption.of(last, upNext, playable) ?: return null
            return MiniPlayerPick(resume.episode, resume.startMs, isPlaying = false, loaded = false)
        }
    }
}
