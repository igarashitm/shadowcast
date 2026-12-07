package io.github.igarashitm.shadowcast.sync

/** What playback did, as far as sync cares (#70). */
enum class PlaybackChange {
    /** Paused, from anywhere: the app, the notification, a headset, a watch or another app taking audio focus. */
    Paused,

    /** Played to the end; the episode is marked played and Up Next may move on. */
    Ended,

    /** Started or resumed. */
    Started,
}

/** A sync to run [delayMs] from now, replacing one requested earlier that hasn't run yet. */
data class SyncRequest(val reason: String, val delayMs: Long) {
    /** Runs as soon as possible, not after a delay, so it may use the expedited quota. */
    val immediate: Boolean get() = delayMs <= 0
}

/**
 * When playback makes the device sync (#70). A pause or an episode's end is what the other device
 * needs for a hand-off, so each one syncs a few seconds later, whether or not the app is on screen:
 * the request goes to WorkManager ([SyncWorker.soon]), which runs it even after Android has frozen
 * or ended the process, as can happen soon after a pause with the app in the background. The delay
 * lets the position and played mark be saved first and makes a few pauses in a row one write.
 * Starting playback changes nothing worth writing until the next pause.
 */
object SyncTriggers {
    const val AFTER_PLAYBACK_MS = 5_000L

    fun of(change: PlaybackChange): SyncRequest? = when (change) {
        PlaybackChange.Paused -> SyncRequest("paused", AFTER_PLAYBACK_MS)
        PlaybackChange.Ended -> SyncRequest("episode finished", AFTER_PLAYBACK_MS)
        PlaybackChange.Started -> null
    }
}
