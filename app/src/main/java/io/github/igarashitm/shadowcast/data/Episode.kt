package io.github.igarashitm.shadowcast.data

import android.net.Uri

/**
 * An episode, from a local file or a subscribed podcast, with where the user is in it and how far
 * transcription got. [uri] is null until the audio is on the device (feed episodes not downloaded yet).
 */
data class Episode(
    val id: String,
    val uri: Uri?,
    val title: String,
    val durationMs: Long,
    val positionMs: Long = 0L,
    /** Null until the user opens the episode. */
    val lastOpenedAt: Long? = null,
    /** End of the last transcribed phrase; transcription resumes from here. */
    val transcribedMs: Long = 0L,
    val transcriptComplete: Boolean = false,
    val podcastId: Long? = null,
    val publishedAt: Long? = null,
    val audioUrl: String? = null,
    val description: String? = null,
    /** When it was finished or marked played; null while new or in progress (see [progress]). */
    val playedAt: Long? = null,
)
