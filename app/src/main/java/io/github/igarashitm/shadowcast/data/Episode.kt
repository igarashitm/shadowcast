package io.github.igarashitm.shadowcast.data

import android.net.Uri

/** An audio file the user has opened, with where they are in it and how far transcription got. */
data class Episode(
    val id: String,
    val uri: Uri,
    val title: String,
    val durationMs: Long,
    val positionMs: Long = 0L,
    val lastOpenedAt: Long = System.currentTimeMillis(),
    /** End of the last transcribed phrase; transcription resumes from here. */
    val transcribedMs: Long = 0L,
    val transcriptComplete: Boolean = false,
)
