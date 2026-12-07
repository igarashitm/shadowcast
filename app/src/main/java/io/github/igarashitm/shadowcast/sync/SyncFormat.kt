package io.github.igarashitm.shadowcast.sync

import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A sync file this version can't read: not JSON, or written by a newer format. */
class SyncFormatException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * The JSON of a [SyncFile] (#70), independent of where it is stored, and of the [LocalState] a
 * device keeps between syncs. A stamped value is `{"v": value, "at": millis, "d": device}`.
 * [VERSION] goes up only for changes older readers would misread; they then skip the file. A new
 * optional field doesn't count: older readers ignore it (an episode's `opened`, added for Recent),
 * and this version reads files without it.
 */
object SyncFormat {
    const val VERSION = 1

    private fun section(file: SyncFile): JSONObject = JSONObject()
        .put("format", VERSION)
        .put("device", file.device)
        .put("writtenAt", file.writtenAt)
        .put("label", file.label)
        .put("writes", file.writes)
        .put(
            "podcasts",
            JSONArray(
                file.podcasts.entries.sortedBy { it.key }.map { (url, record) ->
                    JSONObject()
                        .put("feedUrl", url)
                        .put("subscribed", stamped(record.subscribed) { it })
                        .putOpt("sort", record.sort?.let { s -> stamped(s) { it } })
                        .putOpt(
                            "autoDownload",
                            record.autoDownload?.let { s ->
                                stamped(s) { JSONObject().put("enabled", it.enabled).put("keepLatest", it.keepLatest) }
                            },
                        )
                        .putOpt("language", record.language?.let { s -> stamped(s) { it ?: JSONObject.NULL } })
                        .putOpt("movedTo", record.movedTo)
                },
            ),
        )
        .put(
            "episodes",
            JSONArray(
                file.episodes.entries.sortedWith(compareBy({ it.key.feedUrl }, { it.key.item })).map { (key, record) ->
                    key(key)
                        .putOpt("played", record.played?.let { s -> stamped(s) { it } })
                        .putOpt("position", record.position?.let { s -> stamped(s) { it } })
                        .putOpt("opened", record.opened?.let { s -> stamped(s) { it ?: JSONObject.NULL } })
                },
            ),
        )
        .putOpt("upNext", file.upNext?.let { s -> stamped(s) { list -> JSONArray(list.map(::key)) } })

    fun encode(file: SyncFile): String = section(file).toString()

    fun decode(text: String): SyncFile = parse(text, ::section)

    /**
     * The shared sync file of the picker storage: one section per device, each as [encode] writes
     * a device's own file. An empty file (just created) has no sections.
     */
    fun encodeShared(files: List<SyncFile>): String = JSONObject()
        .put("format", VERSION)
        .put("app", "Shadowcast sync (experimental)")
        .put("devices", JSONArray(files.sortedBy { it.device }.map(::section)))
        .toString(1)

    fun decodeShared(text: String): List<SyncFile> {
        if (text.isBlank()) return emptyList()
        return parse(text) { json -> json.objects("devices").map(::section) }
    }

    private fun section(json: JSONObject): SyncFile = SyncFile(
        device = json.getString("device"),
        writtenAt = json.getLong("writtenAt"),
        label = json.optString("label"),
        writes = json.optLong("writes"),
        podcasts = json.objects("podcasts").associate { p ->
            p.getString("feedUrl") to PodcastRecord(
                subscribed = p.stamped("subscribed") { v, k -> v.getBoolean(k) }
                    ?: throw JSONException("podcast without subscribed"),
                sort = p.stamped("sort") { v, k -> v.getString(k) },
                autoDownload = p.stamped("autoDownload") { v, k ->
                    v.getJSONObject(k).let { AutoDownload(it.getBoolean("enabled"), it.getInt("keepLatest")) }
                },
                language = p.stamped("language") { v, k -> if (v.isNull(k)) null else v.getString(k) },
                movedTo = p.optString("movedTo").ifEmpty { null },
            )
        },
        episodes = json.objects("episodes").associate { e ->
            key(e) to EpisodeRecord(
                played = e.stamped("played") { v, k -> v.getBoolean(k) },
                position = e.stamped("position") { v, k -> v.getLong(k) },
                opened = e.stamped("opened") { v, k -> if (v.isNull(k)) null else v.getLong(k) },
            )
        },
        upNext = json.stamped("upNext") { v, k ->
            v.getJSONArray(k).let { array -> (0 until array.length()).map { key(array.getJSONObject(it)) } }
        },
    )

    fun encodeLocal(state: LocalState): String = JSONObject()
        .put("format", VERSION)
        .put(
            "podcasts",
            JSONArray(
                state.podcasts.map { (url, p) ->
                    JSONObject()
                        .put("feedUrl", url)
                        .put("sort", p.sort)
                        .put("autoDownload", p.autoDownload.enabled)
                        .put("keepLatest", p.autoDownload.keepLatest)
                        .put("language", p.language ?: JSONObject.NULL)
                        .put("subscribedAt", p.subscribedAt)
                },
            ),
        )
        .put(
            "episodes",
            JSONArray(
                state.episodes.filter { it.value.played || it.value.positionMs > 0 || it.value.openedAt != null }
                    .map { (key, e) ->
                        key(key).put("played", e.played).put("positionMs", e.positionMs).putOpt("openedAt", e.openedAt)
                    },
            ),
        )
        .put("upNext", JSONArray(state.upNext.map(::key)))
        .toString()

    /**
     * The saved [LocalState]. Episodes at their defaults aren't saved; they read back as missing,
     * which [SyncMerge.stamp] treats the same as unplayed at the start.
     */
    fun decodeLocal(text: String): LocalState = parse(text) { json ->
        LocalState(
            podcasts = json.objects("podcasts").associate { p ->
                p.getString("feedUrl") to LocalPodcast(
                    sort = p.getString("sort"),
                    autoDownload = AutoDownload(p.getBoolean("autoDownload"), p.getInt("keepLatest")),
                    language = if (p.isNull("language")) null else p.getString("language"),
                    subscribedAt = p.getLong("subscribedAt"),
                )
            },
            episodes = json.objects("episodes").associate { e ->
                key(e) to LocalEpisode(
                    e.getBoolean("played"),
                    e.getLong("positionMs"),
                    openedAt = if (e.has("openedAt")) e.getLong("openedAt") else null,
                )
            },
            upNext = json.objects("upNext").map(::key),
        )
    }

    private fun <T> parse(text: String, read: (JSONObject) -> T): T = try {
        val json = JSONObject(text)
        val version = json.optInt("format", 0)
        if (version !in 1..VERSION) throw SyncFormatException("Sync format $version isn't supported")
        read(json)
    } catch (e: JSONException) {
        throw SyncFormatException("Not a sync file: ${e.message}", e)
    }

    private fun key(key: EpisodeKey): JSONObject = JSONObject().put("feedUrl", key.feedUrl).put("item", key.item)

    private fun key(json: JSONObject) = EpisodeKey(json.getString("feedUrl"), json.getString("item"))

    private fun <T> stamped(stamped: Stamped<T>, value: (T) -> Any): JSONObject =
        JSONObject().put("v", value(stamped.value)).put("at", stamped.at).put("d", stamped.device)

    private fun <T> JSONObject.stamped(name: String, value: (JSONObject, String) -> T): Stamped<T>? {
        val s = optJSONObject(name) ?: return null
        return Stamped(value(s, "v"), s.getLong("at"), s.getString("d"))
    }

    private fun JSONObject.objects(name: String): List<JSONObject> {
        val array = optJSONArray(name) ?: return emptyList()
        return (0 until array.length()).map { array.getJSONObject(it) }
    }
}
