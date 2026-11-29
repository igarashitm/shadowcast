package io.github.igarashitm.shadowcast.data

/**
 * What a media button resumes when nothing is loaded, after a reboot or once the service has
 * stopped (#67): the episode opened last, where it was left, like opening it in the app.
 *
 * When that one is finished or isn't [playable] (a removed download, or a file whose permission is
 * gone), the first playable episode in Up Next starts instead, from its saved position, as if the
 * queue had continued. A finished episode is never started over (a headset's play button
 * replaying an hour from the start would be a surprise), so with nothing else to play the button
 * does nothing.
 */
object PlaybackResumption {
    class Resume(val episode: Episode, val startMs: Long)

    fun of(last: Episode?, upNext: List<Episode>, playable: (Episode) -> Boolean): Resume? {
        val episode = sequenceOf(last).plus(upNext).filterNotNull()
            .firstOrNull { playable(it) && !isFinished(it) }
            ?: return null
        return Resume(episode, episode.positionMs.coerceAtLeast(0))
    }

    private fun isFinished(episode: Episode): Boolean = episode.playedAt != null &&
        (episode.positionMs <= 0 || PlayedRules.isNearEnd(episode.positionMs, episode.durationMs))
}
