package io.github.igarashitm.shadowcast.data.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.data.EpisodeSort
import io.github.igarashitm.shadowcast.data.QueueMode
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every app update runs these migrations: a library made by any earlier version must open in this
 * one with its data. Each old database is built from its committed schema (`app/schemas`), exactly
 * as that version created it, then opened with the app's own [ShadowcastDatabase], which runs the
 * AutoMigrations and checks every table against the current entities, as on a user's upgrade.
 *
 * (Room's MigrationTestHelper reads the schemas as assets, which JVM tests only get from the app's
 * own merged assets; building the old database from the same JSON avoids shipping the schemas in
 * debug builds.)
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun schemaFile(version: Int): File = listOf("schemas", "app/schemas")
        .map { File(it, "${ShadowcastDatabase::class.java.name}/$version.json") }
        .first { it.isFile }

    /** A database [name] as schema [version] created it, with [rows] written into it. */
    private fun createAt(version: Int, name: String, rows: (SQLiteDatabase) -> Unit = {}) {
        val schema = JSONObject(schemaFile(version).readText()).getJSONObject("database")
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.version = version
            rows(db)
        }
    }

    /** Opens [name] with the app's database, migrating and validating it, and reads it with [read]. */
    private fun <T> openCurrent(name: String, read: suspend (ShadowcastDatabase) -> T): T {
        val db = Room.databaseBuilder(context, ShadowcastDatabase::class.java, name).build()
        try {
            return runBlocking { read(db) }
        } finally {
            db.close()
        }
    }

    private fun SQLiteDatabase.add(table: String, vararg values: Pair<String, Any?>) {
        val row = ContentValues()
        for ((key, value) in values) {
            when (value) {
                null -> row.putNull(key)
                is String -> row.put(key, value)
                is Long -> row.put(key, value)
                is Int -> row.put(key, value)
                is Boolean -> row.put(key, value)
                else -> error("unsupported $value")
            }
        }
        check(insert(table, null, row) >= 0) { "insert into $table failed" }
    }

    @Test
    fun everyVersionMigratesToTheCurrentOne() {
        for (version in 1 until CURRENT) {
            createAt(version, "v$version.db")
            val podcasts = openCurrent("v$version.db") { it.podcasts().listAll() }
            assertTrue("version $version", podcasts.isEmpty())
        }
    }

    @Test
    fun theFirstVersionsLibrarySurvivesWithItsPositions() {
        createAt(1, "library-v1.db") { db ->
            db.add(
                "podcasts",
                "id" to 7L,
                "feedUrl" to "https://example.com/feed.xml",
                "title" to "Shadow Practice",
                "author" to "Linda",
                "subscribedAt" to 1_000L,
                "lastRefreshedAt" to 2_000L,
            )
            db.add(
                "episodes",
                "id" to "p7-a",
                "podcastId" to 7L,
                "feedKey" to "guid-a",
                "title" to "Idioms you can use today",
                "audioUrl" to "https://example.com/a.mp3",
                "localUri" to "file:///episodes/a.mp3",
                "durationMs" to 69_000L,
                "positionMs" to 35_850L,
                "lastOpenedAt" to 3_000L,
                "transcribedMs" to 40_000L,
                "transcriptComplete" to false,
                "addedAt" to 1_500L,
            )
            db.add(
                "episodes",
                "id" to "file-b",
                "title" to "A local file",
                "localUri" to "content://files/b.mp3",
                "durationMs" to 60_000L,
                "positionMs" to 0L,
                "transcribedMs" to 60_000L,
                "transcriptComplete" to true,
                "addedAt" to 1_600L,
            )
        }

        openCurrent("library-v1.db") { db ->
            val podcast = requireNotNull(db.podcasts().get(7L))
            assertEquals("https://example.com/feed.xml", podcast.feedUrl)
            assertEquals("Shadow Practice", podcast.title)
            assertEquals(2_000L, podcast.lastRefreshedAt)
            assertTrue("auto-download is on by default", podcast.autoDownload)
            assertEquals(3, podcast.keepLatest)
            assertEquals(QueueMode.End, podcast.queueMode)
            assertEquals(EpisodeSort.NewestFirst, podcast.episodeSort)

            val episode = requireNotNull(db.episodes().get("p7-a"))
            assertEquals(7L, episode.podcastId)
            assertEquals(35_850L, episode.positionMs)
            assertEquals(3_000L, episode.lastOpenedAt)
            assertEquals(40_000L, episode.transcribedMs)
            assertFalse(episode.transcriptComplete)
            assertEquals("file:///episodes/a.mp3", episode.localUri)
            assertNull("not played", episode.playedAt)
            assertNull("not on Up Next", episode.queuePosition)
            assertNull(episode.download)
            assertEquals(0L, episode.downloadedBytes)

            val file = requireNotNull(db.episodes().get("file-b"))
            assertNull(file.podcastId)
            assertTrue(file.transcriptComplete)
            assertTrue(db.episodes().observeQueue().first().isEmpty())
        }
    }

    @Test
    fun laterFeaturesDataSurvives() {
        createAt(13, "library-v13.db") { db ->
            db.add(
                "podcasts",
                "id" to 1L,
                "feedUrl" to "https://example.com/feed.xml",
                "title" to "Shadow Practice",
                "subscribedAt" to 1_000L,
                "autoDownload" to false,
                "keepLatest" to 5,
                "lastRefreshError" to "HTTP 500",
                "categories" to "Education",
                "queueMode" to "Front",
                "language" to "en-US",
            )
            for ((i, id) in listOf("second", "first").withIndex()) {
                db.add(
                    "episodes",
                    "id" to id,
                    "podcastId" to 1L,
                    "feedKey" to "guid-$id",
                    "title" to "Episode $id",
                    "durationMs" to 600_000L,
                    "positionMs" to 120_000L,
                    "transcribedMs" to 0L,
                    "transcriptComplete" to false,
                    "addedAt" to 1_000L,
                    "localUri" to "file:///episodes/$id.mp3",
                    "queuePosition" to (2L - i),
                )
            }
            db.add(
                "episodes",
                "id" to "played",
                "podcastId" to 1L,
                "feedKey" to "guid-played",
                "title" to "Episode played",
                "durationMs" to 600_000L,
                "positionMs" to 599_000L,
                "transcribedMs" to 600_000L,
                "transcriptComplete" to true,
                "addedAt" to 1_000L,
                "playedAt" to 5_000L,
                "download" to "Failed",
                "downloadedBytes" to 1_234L,
                "downloadError" to "http:404",
                "transcriptEngine" to "Parakeet TDT 0.6B",
                "transcriptUrl" to "https://example.com/a.vtt",
                "transcriptType" to "text/vtt",
                "chaptersUrl" to "https://example.com/chapters.json",
                "alignment" to "{\"key\":\"k\"}",
                "textTranscriptUrl" to "https://example.com/a.html",
                "textTranscriptType" to "text/html",
                "transcriptSource" to "publisher",
                "publisherEngine" to "Publisher (WebVTT)",
                "publisherError" to null,
                "publisherRetryAt" to 9_000L,
            )
        }

        openCurrent("library-v13.db") { db ->
            val podcast = requireNotNull(db.podcasts().get(1L))
            assertFalse(podcast.autoDownload)
            assertEquals(5, podcast.keepLatest)
            assertEquals("HTTP 500", podcast.lastRefreshError)
            assertEquals(QueueMode.Front, podcast.queueMode)
            assertEquals("en-US", podcast.language)
            assertNull("added later", podcast.languageOverride)

            assertEquals(
                "Up Next keeps its order",
                listOf("first", "second"),
                db.episodes().observeQueue().first().map {
                    it.id
                },
            )
            assertEquals(120_000L, requireNotNull(db.episodes().get("first")).positionMs)

            val played = requireNotNull(db.episodes().get("played"))
            assertEquals(5_000L, played.playedAt)
            assertEquals(599_000L, played.positionMs)
            assertEquals(DownloadState.Failed, played.download)
            assertEquals(1_234L, played.downloadedBytes)
            assertEquals("http:404", played.downloadError)
            assertTrue(played.transcriptComplete)
            assertEquals("Parakeet TDT 0.6B", played.transcriptEngine)
            assertEquals("https://example.com/a.vtt", played.transcriptUrl)
            assertEquals("https://example.com/chapters.json", played.chaptersUrl)
            assertEquals("{\"key\":\"k\"}", played.alignment)
            assertEquals("https://example.com/a.html", played.textTranscriptUrl)
            assertEquals("publisher", played.transcriptSource)
            assertEquals("Publisher (WebVTT)", played.publisherEngine)
            assertEquals(9_000L, played.publisherRetryAt)
            assertNull("added later", played.audioKey)
        }
    }

    private companion object {
        const val CURRENT = 17
    }
}
