package io.github.igarashitm.shadowcast.data

/**
 * What a media button resumes when nothing is loaded, after a reboot or once the service has
 * stopped (#67): the episode opened last, where it was left, like opening it in the app.
 *
 * An episode that was finished isn't started over: a headset's play button replaying the last
 * hour from the start would be a surprise, so there's nothing to resume and the button does
 * nothing. One that isn't [playable] (a removed download, or a file whose permission is gone) has
 * nothing to play either.
 */
object PlaybackResumption {
    class Resume(val episode: Episode, val startMs: Long)

    fun of(last: Episode?, playable: (Episode) -> Boolean): Resume? {
        if (last == null || !playable(last)) return null
        val finished = last.playedAt != null &&
            (last.positionMs <= 0 || PlayedRules.isNearEnd(last.positionMs, last.durationMs))
        return if (finished) null else Resume(last, last.positionMs.coerceAtLeast(0))
    }
}
