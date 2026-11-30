package io.github.igarashitm.shadowcast.feed

import java.io.IOException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * A podcast found by name: enough to show it, filter it ([ShowFilters]) and subscribe to its
 * feed. [title] is null when the directory gives none, so the UI can name it in the device's
 * language. [genres] are the directory's categories by Apple's English names, the primary one
 * first; [releasedAt] is its latest episode. [language] is the base language the directory gives,
 * if any; the on-device guess fills in for the others. [foundBy] lists the directories that found
 * it, best first, once results are merged ([SearchMerge]).
 */
data class SearchResult(
    val title: String?,
    val author: String?,
    val feedUrl: String,
    val artworkUrl: String?,
    val episodeCount: Int?,
    val genres: List<String> = emptyList(),
    val releasedAt: Long? = null,
    val explicit: Boolean = false,
    val language: String? = null,
    val foundBy: List<Directory> = emptyList(),
    /** The show's place in the category chart it came from (#53), 1 for the top; null for search results. */
    val chartRank: Int? = null,
)

/** Why a podcast search failed (#64); the UI says it in the device's language. */
sealed interface SearchError {
    data class DirectoryStatus(val code: Int) : SearchError

    data object Unreachable : SearchError

    data object UnexpectedAnswer : SearchError
}

/** A podcast search failed for [reason]; the message is a short English description for the log. */
class SearchException(val reason: SearchError, cause: Throwable? = null) : IOException(reason.toString(), cause)

/**
 * Searches the Apple Podcasts directory (iTunes Search API): no API key and a broad catalog. Only
 * the search text is sent (see the README's network section); results without a public feed are
 * left out, since Shadowcast subscribes to feeds directly.
 */
class PodcastSearch(private val client: OkHttpClient, private val endpoint: String = ENDPOINT) : PodcastDirectory {
    override val directory = Directory.Apple

    override suspend fun search(query: String): List<SearchResult> {
        val url = endpoint.toHttpUrl().newBuilder()
            .addQueryParameter("term", query.trim())
            .addQueryParameter("media", "podcast")
            .addQueryParameter("entity", "podcast")
            .addQueryParameter("limit", LIMIT.toString())
            .build()
        val text = client.directoryGet(Request.Builder().url(url).build())
        return parseAnswer { parse(text) }
    }

    companion object {
        private const val ENDPOINT = "https://itunes.apple.com/search"

        /** The API's maximum: a short word matches many shows, and the filter chips need enough of them. */
        private const val LIMIT = 200

        fun parse(json: String): List<SearchResult> {
            val results = JSONObject(json).getJSONArray("results")
            return (0 until results.length()).map { results.getJSONObject(it) }.mapNotNull(::resultOf)
                .distinctBy { it.feedUrl }
        }

        /** One of Apple's search or lookup results, or null when it has no public feed. */
        internal fun resultOf(r: JSONObject): SearchResult? {
            val feed = r.optString("feedUrl").ifBlank { null } ?: return null
            return SearchResult(
                title = r.optString("collectionName").ifBlank { r.optString("trackName") }.ifBlank { null },
                author = r.optString("artistName").ifBlank { null },
                feedUrl = feed,
                artworkUrl = listOf("artworkUrl600", "artworkUrl100", "artworkUrl60")
                    .firstNotNullOfOrNull { key -> r.optString(key).ifBlank { null } },
                episodeCount = r.optInt("trackCount", 0).takeIf { it > 0 },
                genres = genresOf(r),
                releasedAt = r.optString("releaseDate").ifBlank { null }?.let(FeedValues::parseDate),
                explicit = r.optString("collectionExplicitness") == "explicit" ||
                    r.optString("trackExplicitness") == "explicit" ||
                    r.optString("contentAdvisoryRating").equals("Explicit", ignoreCase = true),
            )
        }

        /** "Podcasts" is on every result, so it isn't a category to filter by. */
        private const val ALL_PODCASTS = "Podcasts"

        private fun genresOf(r: JSONObject): List<String> {
            val genres = r.optJSONArray("genres")?.let { array -> (0 until array.length()).map { array.optString(it) } }
            return (listOf(r.optString("primaryGenreName")) + genres.orEmpty())
                .filter { it.isNotBlank() && it != ALL_PODCASTS }
                .distinct()
        }

        /** True when [input] reads as a feed address rather than search words. */
        fun isAddress(input: String): Boolean = FeedUrls.normalize(input) != null
    }
}
