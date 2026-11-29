package io.github.igarashitm.shadowcast.data

import java.security.MessageDigest

/** Naming rules for audio files the user opens directly (not from a podcast). */
object LocalFiles {
    /** A stable episode id for the file at [uri]: the same file always maps to the same transcript. */
    fun episodeId(uri: String): String = MessageDigest.getInstance("SHA-1").digest(uri.toByteArray())
        .take(8).joinToString("") { "%02x".format(it) }

    /**
     * The title shown for a file: its display name, else the last path segment, without the
     * extension, else [untitled] (in the language the app shows when the file is opened).
     */
    fun title(displayName: String?, lastPathSegment: String?, untitled: String): String =
        (displayName ?: lastPathSegment)?.substringBeforeLast('.')?.ifBlank { null } ?: untitled
}
