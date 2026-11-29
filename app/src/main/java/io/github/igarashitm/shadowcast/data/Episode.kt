package io.github.igarashitm.shadowcast.data

import android.net.Uri
import io.github.igarashitm.shadowcast.data.db.DownloadState
import io.github.igarashitm.shadowcast.transcript.SourceFacts
import io.github.igarashitm.shadowcast.transcript.TranscriptSource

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
    val download: DownloadState? = null,
    val downloadedBytes: Long = 0L,
    /** Size from the feed, if it gave one; used for download progress until the server says. */
    val audioBytes: Long? = null,
    val downloadError: String? = null,
    /** Place in Up Next, or null when not queued. */
    val queuePosition: Long? = null,
    /** The episode's artwork, the podcast's, or a local file's embedded picture. */
    val artworkUrl: String? = null,
    /** What made the saved transcript, e.g. "ML Kit Basic", or null if there is none yet. */
    val transcriptEngine: String? = null,
    /** A timed transcript the publisher links from the feed, used instead of transcribing on device. */
    val transcriptUrl: String? = null,
    val transcriptType: String? = null,
    /** An untimed publisher transcript (HTML or text), when the feed has no timed one. */
    val textTranscriptUrl: String? = null,
    val textTranscriptType: String? = null,
    /** The transcript the user chose ("publisher" or "device"; see `TranscriptSource`), or null for the default. */
    val transcriptSource: String? = null,
    /** The language the user chose for an opened file (#59); null for the study language. */
    val languageOverride: String? = null,
    /** The saved publisher transcript's label, e.g. "Publisher (WebVTT)"; null until one is saved. */
    val publisherEngine: String? = null,
    val publisherError: String? = null,
    val publisherRetryAt: Long? = null,
    val chaptersUrl: String? = null,
    /** The publisher transcript's sync with this file's audio (#56), as `AlignmentCodec` JSON; null until synced. */
    val alignment: String? = null,
    /** The downloaded file's key (`AudioFileKey`), kept across deleted downloads to notice a different re-download. */
    val audioKey: String? = null,
)

/** What [this] episode has, for choosing which transcript the player and the playback service use (#57, #66). */
fun Episode.sourceFacts() = SourceFacts(
    publisherLinked = transcriptUrl != null || textTranscriptUrl != null,
    publisherUntimed = transcriptUrl == null && textTranscriptUrl != null,
    publisherReady = publisherEngine != null,
    publisherRetryAtMs = publisherRetryAt,
    choice = TranscriptSource.of(transcriptSource),
)
