package io.github.igarashitm.shadowcast.feed

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * A chapter from a Podcasting 2.0 chapters file. [title] is null when the file gives none, so the
 * UI can name it in the device's language. [url] is a web link the publisher attached, if any.
 */
data class Chapter(val startMs: Long, val title: String?, val url: String?)

/** Downloads and reads `<podcast:chapters>` JSON files (application/json+chapters). */
class Chapters(private val client: OkHttpClient) {
    suspend fun load(url: String): List<Chapter> = withContext(Dispatchers.IO) {
        val text = client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("The chapters server answered ${response.code}")
            val source = response.body.source()
            if (source.request(MAX_BYTES + 1L)) throw IOException("The chapters file is too large")
            source.readUtf8()
        }
        try {
            parse(text)
        } catch (e: Exception) {
            throw IOException("Couldn't read the chapters file", e)
        }
    }

    companion object {
        private const val MAX_BYTES = 1024 * 1024

        /** Chapters in time order; entries marked `"toc": false` are meant to stay hidden. */
        fun parse(json: String): List<Chapter> {
            val list = JSONObject(json).getJSONArray("chapters")
            return (0 until list.length()).map { list.getJSONObject(it) }
                .filter { it.optBoolean("toc", true) }
                .map { c ->
                    Chapter(
                        startMs = (c.getDouble("startTime") * 1000).toLong(),
                        title = c.optString("title").trim().ifEmpty { null },
                        url = ShowNotes.safeUrl(c.optString("url")),
                    )
                }
                .sortedBy { it.startMs }
        }
    }
}
