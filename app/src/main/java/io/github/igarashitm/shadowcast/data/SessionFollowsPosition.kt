package io.github.igarashitm.shadowcast.data

/** A newer position a sync brought for [episodeId], the episode loaded in the player here. */
data class SyncedPosition(val episodeId: String, val positionMs: Long)

/**
 * The paused session follows the position another device reached in the episode loaded here (#70):
 * the user switched devices with it, so the playback service seeks there and play, the car and the
 * notification start where they left off, and the full player, if open, shows that phrase as on
 * open. Never while it plays: a sync doesn't make playing audio jump.
 */
object SessionFollowsPosition {
    /** Where to move the player showing [currentId] at [positionMs], or null to leave it. */
    fun of(synced: SyncedPosition?, currentId: String?, isPlaying: Boolean, positionMs: Long): Long? =
        synced?.takeIf { it.episodeId == currentId && !isPlaying && it.positionMs != positionMs }?.positionMs
}
