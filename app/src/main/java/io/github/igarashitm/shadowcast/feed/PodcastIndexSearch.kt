package io.github.igarashitm.shadowcast.feed

import java.security.MessageDigest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Searches Podcast Index (api.podcastindex.org, #71), an open index with categories, and lists
 * its trending shows for a category and language when nothing is typed. Requests are signed with
 * the app's API key and secret, given to the build and never committed ([isAvailable]); builds
 * without them leave Podcast Index out. Only the words, or a category and the study language,
 * are sent, never a country.
 */
class PodcastIndexSearch(
    private val client: OkHttpClient,
    private val key: String,
    private val secret: String,
    private val endpoint: String = ENDPOINT,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : PodcastDirectory {
    override val directory = Directory.PodcastIndex

    override suspend fun search(query: String): List<SearchResult> = get(
        "$endpoint/search/byterm".toHttpUrl().newBuilder()
            .addQueryParameter("q", query.trim())
            .addQueryParameter("max", MAX.toString())
            .build(),
    )

    /** The shows trending now in [category] (one of Apple's top-level names) and [language] (a base code). */
    suspend fun trending(category: String, language: String): List<SearchResult> = get(
        "$endpoint/podcasts/trending".toHttpUrl().newBuilder()
            .addQueryParameter("max", MAX.toString())
            .addQueryParameter("lang", language)
            .addQueryParameter("cat", categoryParameter(category))
            .build(),
    )

    private suspend fun get(url: HttpUrl): List<SearchResult> {
        val request = Request.Builder().url(url)
        for ((name, value) in authHeaders(key, secret, nowMs() / 1000)) request.header(name, value)
        val text = client.directoryGet(request.build())
        return parseAnswer { parse(text) }
    }

    companion object {
        private const val ENDPOINT = "https://api.podcastindex.org/api/1.0"
        private const val MAX = 100

        /** Whether this build has Podcast Index credentials. */
        fun isAvailable(key: String, secret: String): Boolean = key.isNotBlank() && secret.isNotBlank()

        /**
         * Podcast Index's request signature: the key, the time in Unix seconds, and the SHA-1 of
         * key, secret and that time, in lower-case hex.
         */
        fun authHeaders(key: String, secret: String, nowSeconds: Long): List<Pair<String, String>> {
            val digest = MessageDigest.getInstance("SHA-1").digest("$key$secret$nowSeconds".toByteArray())
            return listOf(
                "X-Auth-Key" to key,
                "X-Auth-Date" to nowSeconds.toString(),
                "Authorization" to digest.joinToString("") { "%02x".format(it) },
            )
        }

        /**
         * The `cat` parameter for one of Apple's top-level categories: Podcast Index names its
         * categories with single words, so "Health & Fitness" asks for "Health,Fitness".
         */
        fun categoryParameter(category: String): String = category.split(" & ").joinToString(",")

        fun parse(json: String): List<SearchResult> {
            val feeds = JSONObject(json).optJSONArray("feeds") ?: return emptyList()
            return (0 until feeds.length()).map { feeds.getJSONObject(it) }.mapNotNull { f ->
                val feed = f.optString("url").ifBlank { null } ?: return@mapNotNull null
                if (f.optInt("dead", 0) == 1) return@mapNotNull null
                val names = f.optJSONObject("categories")?.let { c ->
                    c.keys().asSequence().map { c.optString(it) }.toList()
                }
                SearchResult(
                    title = f.optString("title").ifBlank { null },
                    author = f.optString("author").ifBlank { null }
                        ?: f.optString("ownerName").ifBlank { null },
                    feedUrl = feed,
                    artworkUrl = f.optString("artwork").ifBlank { null } ?: f.optString("image").ifBlank { null },
                    episodeCount = f.optInt("episodeCount", 0).takeIf { it > 0 },
                    genres = appleCategories(names.orEmpty()),
                    releasedAt = listOf("newestItemPubdate", "newestItemPublishTime", "lastUpdateTime")
                        .firstNotNullOfOrNull { k -> f.optLong(k, 0).takeIf { it > 0 } }?.times(1000),
                    explicit = f.optBoolean("explicit", false),
                    language = ShowFilters.baseLanguage(f.optString("language").ifBlank { null }),
                )
            }.distinctBy { it.feedUrl }
        }

        /**
         * Podcast Index's category names, with Apple's top-level name added for any of its words
         * ("Health" → "Health & Fitness"), so the category chips, which use Apple's names, match.
         */
        fun appleCategories(names: List<String>): List<String> {
            val top = ShowFilters.TOP_LEVEL_CATEGORIES.filter { apple ->
                apple in names || apple.split(" & ").any { it in names }
            }
            return (top + names).distinct()
        }
    }
}
