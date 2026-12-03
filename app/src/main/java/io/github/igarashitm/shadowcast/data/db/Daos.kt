package io.github.igarashitm.shadowcast.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import io.github.igarashitm.shadowcast.data.EpisodeSort
import io.github.igarashitm.shadowcast.data.QueueMode
import kotlinx.coroutines.flow.Flow

@Dao
interface PodcastDao {
    @Query(
        "SELECT podcasts.*, " +
            "(SELECT COUNT(*) FROM episodes WHERE episodes.podcastId = podcasts.id) AS episodeCount, " +
            "(SELECT COUNT(*) FROM episodes WHERE episodes.podcastId = podcasts.id AND playedAt IS NULL) " +
            "AS unplayedCount, " +
            "EXISTS (SELECT 1 FROM episodes WHERE episodes.podcastId = podcasts.id AND " +
            "(transcriptUrl IS NOT NULL OR textTranscriptUrl IS NOT NULL)) " +
            "AS hasTranscripts, " +
            "(SELECT MAX(publishedAt) FROM episodes WHERE episodes.podcastId = podcasts.id) AS latestPublishedAt " +
            "FROM podcasts ORDER BY title COLLATE NOCASE",
    )
    fun observeAll(): Flow<List<PodcastWithCount>>

    @Query("SELECT * FROM podcasts WHERE id = :id")
    fun observe(id: Long): Flow<PodcastEntity?>

    @Query("SELECT * FROM podcasts WHERE id = :id")
    suspend fun get(id: Long): PodcastEntity?

    @Query("SELECT * FROM podcasts")
    suspend fun listAll(): List<PodcastEntity>

    @Query("UPDATE podcasts SET lastRefreshError = :error WHERE id = :id")
    suspend fun setRefreshError(id: Long, error: String?)

    @Query("UPDATE podcasts SET autoDownload = :autoDownload, keepLatest = :keepLatest WHERE id = :id")
    suspend fun setAutoDownload(id: Long, autoDownload: Boolean, keepLatest: Int)

    @Query("UPDATE podcasts SET queueMode = :mode WHERE id = :id")
    suspend fun setQueueMode(id: Long, mode: QueueMode)

    @Query("UPDATE podcasts SET queueMode = :mode")
    suspend fun setQueueModeForAll(mode: QueueMode)

    @Query("UPDATE podcasts SET episodeSort = :sort WHERE id = :id")
    suspend fun setEpisodeSort(id: Long, sort: EpisodeSort)

    @Query("UPDATE podcasts SET languageOverride = :language WHERE id = :id")
    suspend fun setLanguageOverride(id: Long, language: String?)

    @Query("SELECT * FROM podcasts WHERE feedUrl = :feedUrl")
    suspend fun findByFeedUrl(feedUrl: String): PodcastEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(podcast: PodcastEntity): Long

    @Update
    suspend fun update(podcast: PodcastEntity)

    @Query("DELETE FROM podcasts WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface EpisodeDao {
    @Query(
        "SELECT * FROM episodes WHERE podcastId = :podcastId ORDER BY publishedAt IS NULL, publishedAt DESC, addedAt DESC",
    )
    fun observeForPodcast(podcastId: Long): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episodes WHERE podcastId = :podcastId")
    suspend fun listForPodcast(podcastId: Long): List<EpisodeEntity>

    @Query("SELECT * FROM episodes WHERE podcastId IS NOT NULL")
    suspend fun listPodcastEpisodes(): List<EpisodeEntity>

    @Query("SELECT COUNT(*) FROM episodes WHERE podcastId = :podcastId AND playedAt IS NULL")
    suspend fun unplayedCount(podcastId: Long): Int

    @Query("SELECT * FROM episodes WHERE lastOpenedAt IS NOT NULL ORDER BY lastOpenedAt DESC")
    suspend fun listOpened(): List<EpisodeEntity>

    @Query("SELECT * FROM episodes WHERE lastOpenedAt IS NOT NULL ORDER BY lastOpenedAt DESC LIMIT 1")
    suspend fun lastOpened(): EpisodeEntity?

    @Query("SELECT * FROM episodes WHERE lastOpenedAt IS NOT NULL ORDER BY lastOpenedAt DESC LIMIT 1")
    fun observeLastOpened(): Flow<EpisodeEntity?>

    @Query("SELECT * FROM episodes WHERE transcribedMs > 0 ORDER BY lastOpenedAt IS NULL, lastOpenedAt DESC")
    fun observeTranscribed(): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episodes WHERE id = :id")
    suspend fun get(id: String): EpisodeEntity?

    @Query("SELECT * FROM episodes WHERE id = :id")
    fun observe(id: String): Flow<EpisodeEntity?>

    /** Episodes whose publisher transcript is still in the on-device slot, from before #57. */
    @Query("SELECT * FROM episodes WHERE transcriptEngine LIKE 'Publisher%'")
    suspend fun listWithPublisherInDeviceSlot(): List<EpisodeEntity>

    @Upsert
    suspend fun upsert(episode: EpisodeEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(episodes: List<EpisodeEntity>)

    @Update
    suspend fun updateAll(episodes: List<EpisodeEntity>)

    @Query("DELETE FROM episodes WHERE id = :id")
    suspend fun delete(id: String)

    /** Played episodes leave the Up Next queue. */
    @Query("UPDATE episodes SET playedAt = :playedAt, queuePosition = NULL WHERE id = :id AND playedAt IS NULL")
    suspend fun markPlayedIfNot(id: String, playedAt: Long)

    @Query(
        "UPDATE episodes SET playedAt = :playedAt, positionMs = 0, " +
            "queuePosition = CASE WHEN :playedAt IS NULL THEN queuePosition ELSE NULL END WHERE id = :id",
    )
    suspend fun setPlayed(id: String, playedAt: Long?)

    @Query("SELECT * FROM episodes WHERE queuePosition IS NOT NULL ORDER BY queuePosition")
    fun observeQueue(): Flow<List<EpisodeEntity>>

    /** Adds to the end of Up Next; no-op if already queued. */
    @Query(
        "UPDATE episodes SET queuePosition = (SELECT COALESCE(MAX(queuePosition), 0) + 1 FROM episodes) " +
            "WHERE id = :id AND queuePosition IS NULL",
    )
    suspend fun enqueue(id: String)

    @Query("UPDATE episodes SET queuePosition = NULL WHERE id = :id")
    suspend fun dequeue(id: String)

    @Query("SELECT id FROM episodes WHERE queuePosition IS NOT NULL ORDER BY queuePosition")
    suspend fun queueIds(): List<String>

    @Query("SELECT publishedAt FROM episodes WHERE id = :id")
    suspend fun publishedAt(id: String): Long?

    @Query("UPDATE episodes SET queuePosition = :position WHERE id = :id")
    suspend fun setQueuePosition(id: String, position: Long)

    /** The first queued episode other than [currentId] whose audio is on the device. */
    @Query(
        "SELECT * FROM episodes WHERE queuePosition IS NOT NULL AND localUri IS NOT NULL AND id != :currentId " +
            "ORDER BY queuePosition LIMIT 1",
    )
    suspend fun nextInQueue(currentId: String): EpisodeEntity?

    @Query("UPDATE episodes SET download = :state, downloadedBytes = :bytes, downloadError = :error WHERE id = :id")
    suspend fun setDownload(id: String, state: DownloadState?, bytes: Long, error: String?)

    @Query(
        "UPDATE episodes SET localUri = :localUri, durationMs = CASE WHEN :durationMs > 0 THEN :durationMs " +
            "ELSE durationMs END, download = NULL, downloadedBytes = 0, downloadError = NULL, alignment = NULL, " +
            "audioKey = :audioKey WHERE id = :id",
    )
    suspend fun finishDownload(id: String, localUri: String, durationMs: Long, audioKey: String?)

    @Query(
        "UPDATE episodes SET localUri = NULL, download = NULL, downloadedBytes = 0, downloadError = NULL, " +
            "queuePosition = NULL, alignment = NULL WHERE id = :id",
    )
    suspend fun clearDownload(id: String)

    /** Marks every unplayed episode of a podcast played except the [keep] newest. Returns how many. */
    @Query(
        "UPDATE episodes SET playedAt = :now WHERE podcastId = :podcastId AND playedAt IS NULL AND id NOT IN " +
            "(SELECT id FROM episodes WHERE podcastId = :podcastId " +
            "ORDER BY publishedAt IS NULL, publishedAt DESC, addedAt DESC LIMIT :keep)",
    )
    suspend fun markOlderPlayed(podcastId: Long, keep: Int, now: Long): Int
}
