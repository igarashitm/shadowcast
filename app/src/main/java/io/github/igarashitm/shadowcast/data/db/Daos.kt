package io.github.igarashitm.shadowcast.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PodcastDao {
    @Query(
        "SELECT podcasts.*, (SELECT COUNT(*) FROM episodes WHERE episodes.podcastId = podcasts.id) AS episodeCount " +
            "FROM podcasts ORDER BY title COLLATE NOCASE",
    )
    fun observeAll(): Flow<List<PodcastWithCount>>

    @Query("SELECT * FROM podcasts WHERE id = :id")
    fun observe(id: Long): Flow<PodcastEntity?>

    @Query("SELECT * FROM podcasts WHERE id = :id")
    suspend fun get(id: Long): PodcastEntity?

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

    @Query("SELECT * FROM episodes WHERE lastOpenedAt IS NOT NULL ORDER BY lastOpenedAt DESC")
    suspend fun listOpened(): List<EpisodeEntity>

    @Query("SELECT * FROM episodes WHERE id = :id")
    suspend fun get(id: String): EpisodeEntity?

    @Upsert
    suspend fun upsert(episode: EpisodeEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(episodes: List<EpisodeEntity>)

    @Update
    suspend fun updateAll(episodes: List<EpisodeEntity>)

    @Query("DELETE FROM episodes WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE episodes SET playedAt = :playedAt WHERE id = :id AND playedAt IS NULL")
    suspend fun markPlayedIfNot(id: String, playedAt: Long)

    @Query("UPDATE episodes SET playedAt = :playedAt, positionMs = 0 WHERE id = :id")
    suspend fun setPlayed(id: String, playedAt: Long?)

    @Query("UPDATE episodes SET download = :state, downloadedBytes = :bytes, downloadError = :error WHERE id = :id")
    suspend fun setDownload(id: String, state: DownloadState?, bytes: Long, error: String?)

    @Query(
        "UPDATE episodes SET localUri = :localUri, durationMs = CASE WHEN :durationMs > 0 THEN :durationMs " +
            "ELSE durationMs END, download = NULL, downloadedBytes = 0, downloadError = NULL WHERE id = :id",
    )
    suspend fun finishDownload(id: String, localUri: String, durationMs: Long)

    @Query(
        "UPDATE episodes SET localUri = NULL, download = NULL, downloadedBytes = 0, downloadError = NULL WHERE id = :id",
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
