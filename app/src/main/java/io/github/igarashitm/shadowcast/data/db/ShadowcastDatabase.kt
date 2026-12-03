package io.github.igarashitm.shadowcast.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Library metadata: podcasts and episodes. Transcripts stay in JSON Lines files (see
 * `EpisodeStore`), because they are appended phrase by phrase while transcribing.
 *
 * The schema is exported to `app/schemas/` and committed, so future versions can be checked
 * against it when writing migrations.
 */
@Database(
    entities = [PodcastEntity::class, EpisodeEntity::class],
    version = 17,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17),
    ],
)
abstract class ShadowcastDatabase : RoomDatabase() {
    abstract fun podcasts(): PodcastDao

    abstract fun episodes(): EpisodeDao

    companion object {
        fun create(context: Context): ShadowcastDatabase =
            Room.databaseBuilder(context, ShadowcastDatabase::class.java, "shadowcast.db").build()
    }
}
