package io.github.igarashitm.shadowcast.data

/**
 * When an episode counts as played. Outros, ads and credits mean people rarely hear the last
 * second, so "near the end" is enough: less than [REMAINING_MS] left, or more than [FRACTION] heard.
 */
object PlayedRules {
    const val REMAINING_MS = 30_000L
    const val FRACTION = 0.95

    fun isNearEnd(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0 || positionMs <= 0) return false
        return durationMs - positionMs < REMAINING_MS || positionMs >= durationMs * FRACTION
    }

    /** Where to start an episode: a played one that was left near its end starts over. */
    fun startPosition(positionMs: Long, durationMs: Long, played: Boolean): Long =
        if (played && (positionMs <= 0 || isNearEnd(positionMs, durationMs))) 0L else positionMs
}

enum class EpisodeProgress { New, InProgress, Played }

val Episode.progress: EpisodeProgress
    get() = when {
        playedAt != null -> EpisodeProgress.Played
        positionMs > 0 -> EpisodeProgress.InProgress
        else -> EpisodeProgress.New
    }
