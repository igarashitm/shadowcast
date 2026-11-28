package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.db.EpisodeEntity
import org.json.JSONArray
import org.json.JSONException

/** Reads the `episodes.json` index that versions before the Room database used for opened files. */
object LegacyLibrary {
    fun parse(json: String, now: Long): List<EpisodeEntity> {
        val array = try {
            JSONArray(json)
        } catch (_: JSONException) {
            return emptyList()
        }
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").ifEmpty { null } ?: return@mapNotNull null
            val uri = o.optString("uri").ifEmpty { null } ?: return@mapNotNull null
            EpisodeEntity(
                id = id,
                title = o.optString("title").ifEmpty { "Untitled" },
                localUri = uri,
                durationMs = o.optLong("durationMs"),
                positionMs = o.optLong("positionMs"),
                lastOpenedAt = o.optLong("lastOpenedAt", now).takeIf { it > 0 } ?: now,
                transcribedMs = o.optLong("transcribedMs"),
                transcriptComplete = o.optBoolean("transcriptComplete"),
                addedAt = now,
            )
        }
    }
}
