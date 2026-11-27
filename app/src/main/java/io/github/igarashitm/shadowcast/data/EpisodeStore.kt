package io.github.igarashitm.shadowcast.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import io.github.igarashitm.shadowcast.audio.AudioDecoder
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keeps the episode list and transcripts in app-private storage:
 * - `episodes.json`: metadata for every episode
 * - `transcripts/<id>.jsonl`: one line per transcribed phrase (see [TranscriptCodec])
 */
class EpisodeStore(private val context: Context) {
    private val root = File(context.filesDir, "library").apply { mkdirs() }
    private val indexFile = File(root, "episodes.json")
    private val transcriptDir = File(root, "transcripts").apply { mkdirs() }
    private val lock = Mutex()

    suspend fun list(): List<Episode> = lock.withLock { readIndex() }.sortedByDescending { it.lastOpenedAt }

    suspend fun get(id: String): Episode? = lock.withLock { readIndex().find { it.id == id } }

    /** Returns the stored episode for [uri], creating it if this file hasn't been opened before. */
    suspend fun openOrCreate(uri: Uri): Episode = withContext(Dispatchers.IO) {
        val id = idFor(uri)
        lock.withLock {
            val episodes = readIndex()
            val existing = episodes.find { it.id == id }
            val episode = existing?.copy(lastOpenedAt = System.currentTimeMillis())
                ?: Episode(
                    id = id,
                    uri = uri,
                    title = displayName(uri),
                    durationMs = AudioDecoder.durationMs(context, uri),
                )
            writeIndex(episodes.filter { it.id != id } + episode)
            episode
        }
    }

    suspend fun update(id: String, change: (Episode) -> Episode) = withContext(Dispatchers.IO) {
        lock.withLock {
            val episodes = readIndex()
            writeIndex(episodes.map { if (it.id == id) change(it) else it })
        }
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            val episodes = readIndex()
            episodes.find { it.id == id }?.let { episode ->
                runCatching {
                    context.contentResolver.releasePersistableUriPermission(
                        episode.uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            writeIndex(episodes.filter { it.id != id })
            transcriptFile(id).delete()
        }
    }

    suspend fun loadTranscript(id: String): List<TranscriptSegment> = withContext(Dispatchers.IO) {
        val file = transcriptFile(id)
        if (!file.exists()) emptyList() else file.useLines { TranscriptCodec.decode(it) }
    }

    suspend fun appendSegment(id: String, segment: TranscriptSegment) = withContext(Dispatchers.IO) {
        transcriptFile(id).appendText(TranscriptCodec.encode(segment) + "\n")
    }

    /** Rewrites the transcript file, e.g. to drop a half-written tail before resuming. */
    suspend fun replaceTranscript(id: String, segments: List<TranscriptSegment>) = withContext(Dispatchers.IO) {
        transcriptFile(id).writeText(segments.joinToString("") { TranscriptCodec.encode(it) + "\n" })
    }

    private fun transcriptFile(id: String) = File(transcriptDir, "$id.jsonl")

    private fun idFor(uri: Uri): String = MessageDigest.getInstance("SHA-1").digest(uri.toString().toByteArray())
        .take(8).joinToString("") { "%02x".format(it) }

    private fun displayName(uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return name?.substringBeforeLast('.')?.ifBlank { null } ?: uri.lastPathSegment ?: "Untitled"
    }

    private fun readIndex(): List<Episode> {
        if (!indexFile.exists()) return emptyList()
        val array = runCatching { JSONArray(indexFile.readText()) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            runCatching {
                val o = array.getJSONObject(i)
                Episode(
                    id = o.getString("id"),
                    uri = o.getString("uri").toUri(),
                    title = o.getString("title"),
                    durationMs = o.optLong("durationMs"),
                    positionMs = o.optLong("positionMs"),
                    lastOpenedAt = o.optLong("lastOpenedAt"),
                    transcribedMs = o.optLong("transcribedMs"),
                    transcriptComplete = o.optBoolean("transcriptComplete"),
                )
            }.getOrNull()
        }
    }

    private fun writeIndex(episodes: List<Episode>) {
        val array = JSONArray()
        episodes.forEach { e ->
            array.put(
                JSONObject()
                    .put("id", e.id)
                    .put("uri", e.uri.toString())
                    .put("title", e.title)
                    .put("durationMs", e.durationMs)
                    .put("positionMs", e.positionMs)
                    .put("lastOpenedAt", e.lastOpenedAt)
                    .put("transcribedMs", e.transcribedMs)
                    .put("transcriptComplete", e.transcriptComplete),
            )
        }
        // Write to a temp file and rename, so a crash mid-write can't corrupt the library.
        val tmp = File(root, "episodes.json.tmp")
        tmp.writeText(array.toString())
        tmp.renameTo(indexFile)
    }
}
