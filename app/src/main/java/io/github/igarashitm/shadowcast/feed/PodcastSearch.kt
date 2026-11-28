package io.github.igarashitm.shadowcast.feed

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** A podcast found by name: enough to show it and subscribe to its feed. */
data class SearchResult(
    val title: String,
    val author: String?,
    val feedUrl: String,
    val artworkUrl: String?,
    val episodeCount: Int?,
)

/**
 * Searches the Apple Podcasts directory (iTunes Search API): no API key and a broad catalog. Only
 * the search text is sent (see the README's network section); results without a public feed are
 * left out, since Shadowcast subscribes to feeds directly.
 */
class PodcastSearch(private val client: OkHttpClient, private val endpoint: String = ENDPOINT) {
    suspend fun search(query: String): List<SearchResult> = withContext(Dispatchers.IO) {
        val url = endpoint.toHttpUrl().newBuilder()
            .addQueryParameter("term", query.trim())
            .addQueryParameter("media", "podcast")
            .addQueryParameter("entity", "podcast")
            .addQueryParameter("limit", LIMIT.toString())
            .build()
        val text = try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("The podcast directory answered ${response.code}. Try again later.")
                }
                response.body.string()
            }
        } catch (e: IOException) {
            if (e.message?.startsWith("The podcast directory") == true) throw e
            throw IOException("Couldn't reach the podcast directory. Check your connection and try again.", e)
        }
        try {
            parse(text)
        } catch (e: Exception) {
            throw IOException("The podcast directory sent an unexpected answer. Try again later.", e)
        }
    }

    companion object {
        private const val ENDPOINT = "https://itunes.apple.com/search"
        private const val LIMIT = 25

        fun parse(json: String): List<SearchResult> {
            val results = JSONObject(json).getJSONArray("results")
            return (0 until results.length()).map { results.getJSONObject(it) }.mapNotNull { r ->
                val feed = r.optString("feedUrl").ifBlank { null } ?: return@mapNotNull null
                SearchResult(
                    title = r.optString("collectionName").ifBlank { r.optString("trackName") }.ifBlank { "Untitled" },
                    author = r.optString("artistName").ifBlank { null },
                    feedUrl = feed,
                    artworkUrl = listOf("artworkUrl600", "artworkUrl100", "artworkUrl60")
                        .firstNotNullOfOrNull { key -> r.optString(key).ifBlank { null } },
                    episodeCount = r.optInt("trackCount", 0).takeIf { it > 0 },
                )
            }.distinctBy { it.feedUrl }
        }

        /** True when [input] reads as a feed address rather than search words. */
        fun isAddress(input: String): Boolean = FeedUrls.normalize(input) != null
    }
}
