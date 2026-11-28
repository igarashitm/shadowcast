package io.github.igarashitm.shadowcast.transcript

import org.json.JSONArray
import org.json.JSONObject

/**
 * A synced publisher transcript as saved with its episode (#56): the [map], or why syncing
 * failed, for the audio file identified by [key]. A download with different ads has another key,
 * so it is synced again instead of using a map that no longer fits.
 */
data class StoredAlignment(val key: String, val map: TimeMap?, val failure: String? = null)

object AlignmentCodec {
    fun encode(stored: StoredAlignment): String = JSONObject().apply {
        put("key", stored.key)
        stored.map?.let { map ->
            put("pieces", JSONArray(map.pieces.map { JSONArray(listOf(it.fromMs, it.offsetMs)) }))
            put("ads", JSONArray(map.ads.map { JSONArray(listOf(it.startMs, it.endMs)) }))
        }
        stored.failure?.let { put("failed", it) }
    }.toString()

    /** Null for missing or unreadable data, which just means syncing again. */
    fun decode(json: String?): StoredAlignment? = json?.let {
        runCatching {
            val o = JSONObject(it)
            val pieces = o.optJSONArray("pieces")?.let { array ->
                (0 until array.length()).map { i ->
                    array.getJSONArray(i).let { p -> TimeMap.Piece(p.getLong(0), p.getLong(1)) }
                }
            }
            val ads = o.optJSONArray("ads")?.let { array ->
                (0 until array.length()).map { i ->
                    array.getJSONArray(i).let { a -> AdSpan(a.getLong(0), a.getLong(1)) }
                }
            }.orEmpty()
            StoredAlignment(
                o.getString("key"),
                pieces?.let { p ->
                    TimeMap(p, ads)
                },
                o.optString("failed").ifEmpty { null },
            )
        }.getOrNull()
    }
}
