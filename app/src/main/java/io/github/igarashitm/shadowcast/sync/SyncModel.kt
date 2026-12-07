package io.github.igarashitm.shadowcast.sync

/**
 * A value with when and where it last changed (#70). Of two, the later [at] wins, and the larger
 * [device] id breaks a tie, so every device picks the same winner.
 */
data class Stamped<out T>(val value: T, val at: Long, val device: String) {
    fun beats(other: Stamped<*>): Boolean = at > other.at || (at == other.at && device > other.device)
}

/** The newer of [a] and [b], or whichever exists. */
fun <T> newest(a: Stamped<T>?, b: Stamped<T>?): Stamped<T>? = when {
    a == null -> b
    b == null -> a
    b.beats(a) -> b
    else -> a
}

/** An episode across devices: its podcast's feed URL and its key in that feed (the GUID, else the audio URL). */
data class EpisodeKey(val feedUrl: String, val item: String)

/** A podcast's automatic downloads, saved together as the podcast's dialog saves them. */
data class AutoDownload(val enabled: Boolean, val keepLatest: Int)

/**
 * A podcast as synced, by feed URL. Unsubscribing keeps the record with [subscribed] false, so the
 * removal spreads instead of the podcast coming back from another device. [movedTo] marks an
 * address whose feed now lives at another one, whose record carries the podcast from then on.
 */
data class PodcastRecord(
    val subscribed: Stamped<Boolean>,
    val sort: Stamped<String>? = null,
    val autoDownload: Stamped<AutoDownload>? = null,
    /** The language chosen for the podcast's episodes, or null to follow the feed. */
    val language: Stamped<String?>? = null,
    val movedTo: String? = null,
)

/**
 * An episode as synced. [opened] is when it was last opened, which orders Recent, or null once it
 * was removed from Recent; it is stamped at that time itself, so the latest open or removal on any
 * device wins.
 */
data class EpisodeRecord(
    val played: Stamped<Boolean>? = null,
    val position: Stamped<Long>? = null,
    val opened: Stamped<Long?>? = null,
)

/**
 * One device's part of the sync data: everything it knows, with the stamps of the latest changes
 * from any device. Only [device] writes it; the others read it and merge ([SyncMerge]). Where it
 * is kept is the storage's business ([SyncStorage]): a section of one shared file, or a file per
 * device. [label] names the device for people (its model), and [writes] counts its writes, so a
 * reader can tell whether it saw the latest one.
 */
data class SyncFile(
    val device: String,
    val writtenAt: Long,
    val label: String = "",
    val writes: Long = 0,
    val podcasts: Map<String, PodcastRecord> = emptyMap(),
    val episodes: Map<EpisodeKey, EpisodeRecord> = emptyMap(),
    val upNext: Stamped<List<EpisodeKey>>? = null,
)

/** This device's library as sync sees it, read from the database before and after each sync. */
data class LocalState(
    val podcasts: Map<String, LocalPodcast> = emptyMap(),
    val episodes: Map<EpisodeKey, LocalEpisode> = emptyMap(),
    val upNext: List<EpisodeKey> = emptyList(),
)

data class LocalPodcast(
    val sort: String,
    val autoDownload: AutoDownload,
    val language: String?,
    val subscribedAt: Long,
)

/**
 * [playedAt] and [openedAt] date the first sync's values, when no earlier sync saw them change;
 * [openedAt] is also the Recent time that syncs, null when the episode isn't in Recent.
 */
data class LocalEpisode(
    val played: Boolean,
    val positionMs: Long,
    val playedAt: Long? = null,
    val openedAt: Long? = null,
)
