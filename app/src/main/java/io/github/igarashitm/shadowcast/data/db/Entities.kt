package io.github.igarashitm.shadowcast.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.igarashitm.shadowcast.data.EpisodeSort
import io.github.igarashitm.shadowcast.data.QueueMode

/**
 * A subscribed podcast. [etag] and [lastModified] are the feed's HTTP validators for cheap refreshes;
 * [lastRefreshedAt] is the last successful refresh and [lastRefreshError] why the latest one failed.
 * [autoDownload] keeps the [keepLatest] newest unplayed episodes downloaded.
 */
@Entity(tableName = "podcasts", indices = [Index(value = ["feedUrl"], unique = true)])
data class PodcastEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val feedUrl: String,
    val title: String,
    val author: String?,
    val description: String?,
    val link: String?,
    val artworkUrl: String?,
    val etag: String?,
    val lastModified: String?,
    val subscribedAt: Long,
    val lastRefreshedAt: Long?,
    @ColumnInfo(defaultValue = "NULL") val lastRefreshError: String? = null,
    @ColumnInfo(defaultValue = "1") val autoDownload: Boolean = true,
    @ColumnInfo(defaultValue = "3") val keepLatest: Int = 3,
    /** The feed's iTunes categories, comma-separated. */
    @ColumnInfo(defaultValue = "NULL") val categories: String? = null,
    /** Where this podcast's new downloads join Up Next. */
    @ColumnInfo(defaultValue = "End") val queueMode: QueueMode = QueueMode.End,
    /** The feed's `<language>`, e.g. "en-us", for library filters and the transcription language (#44). */
    @ColumnInfo(defaultValue = "NULL") val language: String? = null,
    /** The language the user chose for this podcast's episodes (#59), overriding [language]; null to follow the feed. */
    @ColumnInfo(defaultValue = "NULL") val languageOverride: String? = null,
    /** The order of the podcast's page. */
    @ColumnInfo(defaultValue = "NewestFirst") val episodeSort: EpisodeSort = EpisodeSort.NewestFirst,
    /** The feed's `<podcast:person>` entries for the show (`FeedPerson.encode`), candidate speaker names (#77). */
    @ColumnInfo(defaultValue = "NULL") val persons: String? = null,
)

/**
 * An episode: either a local file the user opened ([podcastId] is null) or an item from a
 * subscribed feed, identified within its podcast by [feedKey] (see `ParsedEpisode.key`).
 *
 * [localUri] is where the audio can be read from on the device; feed episodes get one once
 * downloaded. [lastOpenedAt] is null until the user opens the episode. Played state survives feed
 * refreshes and deleted downloads, so a played episode is never downloaded or queued again.
 */
@Entity(
    tableName = "episodes",
    foreignKeys = [
        ForeignKey(
            entity = PodcastEntity::class,
            parentColumns = ["id"],
            childColumns = ["podcastId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("podcastId"),
        Index(value = ["podcastId", "feedKey"], unique = true),
        Index("lastOpenedAt"),
        Index("queuePosition"),
    ],
)
data class EpisodeEntity(
    @PrimaryKey val id: String,
    val podcastId: Long? = null,
    val feedKey: String? = null,
    val title: String,
    val description: String? = null,
    val publishedAt: Long? = null,
    val audioUrl: String? = null,
    val audioType: String? = null,
    val audioBytes: Long? = null,
    val artworkUrl: String? = null,
    val localUri: String? = null,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val lastOpenedAt: Long? = null,
    val transcribedMs: Long = 0L,
    val transcriptComplete: Boolean = false,
    val addedAt: Long,
    /** When the episode was finished or marked played; null while new or in progress. */
    @ColumnInfo(defaultValue = "NULL") val playedAt: Long? = null,
    /** A download in progress or failed; null when not downloading (done means [localUri] is set). */
    @ColumnInfo(defaultValue = "NULL") val download: DownloadState? = null,
    @ColumnInfo(defaultValue = "0") val downloadedBytes: Long = 0L,
    /** Why the last download attempt failed, shown to the user. */
    @ColumnInfo(defaultValue = "NULL") val downloadError: String? = null,
    /** Place in the Up Next queue (ascending), or null when not queued. */
    @ColumnInfo(defaultValue = "NULL") val queuePosition: Long? = null,
    /** What made the saved transcript, e.g. "ML Kit Basic"; shown in the player. */
    @ColumnInfo(defaultValue = "NULL") val transcriptEngine: String? = null,
    /** The publisher's transcript chosen from the feed (see `PublisherTranscript.choose`), if any. */
    @ColumnInfo(defaultValue = "NULL") val transcriptUrl: String? = null,
    @ColumnInfo(defaultValue = "NULL") val transcriptType: String? = null,
    /**
     * An untimed (HTML or plain text) transcript from the feed, kept only when the item has no
     * timed one; the ASR benchmark's reference (#40) and later a transcript synced by text (#57).
     */
    @ColumnInfo(defaultValue = "NULL") val textTranscriptUrl: String? = null,
    @ColumnInfo(defaultValue = "NULL") val textTranscriptType: String? = null,
    /**
     * Which transcript the user chose to see ("publisher" or "device"), or null to let the app
     * decide (`TranscriptSources`). [transcribedMs], [transcriptComplete] and [transcriptEngine]
     * describe the on-device transcript; [publisherEngine] labels the saved publisher one.
     */
    @ColumnInfo(defaultValue = "NULL") val transcriptSource: String? = null,
    @ColumnInfo(defaultValue = "NULL") val publisherEngine: String? = null,
    /** Why loading the publisher transcript failed last, and when to try again. */
    @ColumnInfo(defaultValue = "NULL") val publisherError: String? = null,
    @ColumnInfo(defaultValue = "NULL") val publisherRetryAt: Long? = null,
    /**
     * The downloaded file's key (`AudioFileKey`): a re-download with another key (different
     * inserted ads) makes the transcripts timed by the old file wrong, so they are redone.
     */
    @ColumnInfo(defaultValue = "NULL") val audioKey: String? = null,
    /** A Podcasting 2.0 chapters file, shown on the episode page. */
    @ColumnInfo(defaultValue = "NULL") val chaptersUrl: String? = null,
    /** The publisher transcript synced with this download's audio (#56), as `AlignmentCodec` JSON. */
    @ColumnInfo(defaultValue = "NULL") val alignment: String? = null,
    /** The language the user chose for an opened file (#59); null for the study language. */
    @ColumnInfo(defaultValue = "NULL") val languageOverride: String? = null,
    /** The feed's `<podcast:person>` entries for this episode (`FeedPerson.encode`), candidate speaker names (#77). */
    @ColumnInfo(defaultValue = "NULL") val persons: String? = null,
)

enum class DownloadState { Queued, Downloading, Failed }

/** A podcast with how many episodes its feed lists and how many are unplayed, for the subscriptions list. */
data class PodcastWithCount(
    @Embedded val podcast: PodcastEntity,
    @ColumnInfo(name = "episodeCount") val episodeCount: Int,
    @ColumnInfo(name = "unplayedCount") val unplayedCount: Int,
    /** Some episode links a publisher transcript; a query, not a column (about 1 ms per 30,000 episodes). */
    @ColumnInfo(name = "hasTranscripts") val hasTranscripts: Boolean = false,
    /** When the newest episode was published, if any episode says. */
    @ColumnInfo(name = "latestPublishedAt") val latestPublishedAt: Long? = null,
)
