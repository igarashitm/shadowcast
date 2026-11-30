package io.github.igarashitm.shadowcast.feed

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Apple Podcasts' top charts (#53): the 200 most popular shows in a category for one country,
 * which is how Add podcast browses a category with nothing typed. Chart entries carry Apple ids
 * but no feed address, so one batched lookup resolves them all; entries without a public feed are
 * left out. Only the two-letter chart country and the category's genre id are sent, and the
 * country comes from the study language or Settings, never the device's locale or location.
 */
class AppleCharts(private val client: OkHttpClient, private val endpoint: String = ENDPOINT) {
    /** [category]'s chart in [country], best first, each with its [SearchResult.chartRank]. */
    suspend fun top(category: String, country: String): List<SearchResult> {
        val genre = GENRE_IDS[category] ?: return emptyList()
        val chart = client.directoryGet(
            Request.Builder().url(
                "$endpoint/$country/rss/toppodcasts/limit=$LIMIT/genre=$genre/json".toHttpUrl(),
            ).build(),
        )
        val ids = parseAnswer { parseChart(chart) }
        if (ids.isEmpty()) return emptyList()
        val url = "$endpoint/lookup".toHttpUrl().newBuilder()
            .addQueryParameter("country", country)
            .addQueryParameter("id", ids.joinToString(","))
            .build()
        val lookup = client.directoryGet(Request.Builder().url(url).build())
        return parseAnswer { ranked(ids, parseLookup(lookup)) }
    }

    companion object {
        private const val ENDPOINT = "https://itunes.apple.com"
        const val LIMIT = 200

        /** Apple's genre ids of its top-level podcast categories. */
        val GENRE_IDS: Map<String, Int> = mapOf(
            "Arts" to 1301,
            "Business" to 1321,
            "Comedy" to 1303,
            "Education" to 1304,
            "Fiction" to 1483,
            "Government" to 1511,
            "Health & Fitness" to 1512,
            "History" to 1487,
            "Kids & Family" to 1305,
            "Leisure" to 1502,
            "Music" to 1310,
            "News" to 1489,
            "Religion & Spirituality" to 1314,
            "Science" to 1533,
            "Society & Culture" to 1324,
            "Sports" to 1545,
            "Technology" to 1318,
            "True Crime" to 1488,
            "TV & Film" to 1309,
        )

        /** The chart country for a study language: the main country of its podcasts on Apple, else the US. */
        private val COUNTRY_BY_LANGUAGE = mapOf(
            "en" to "us",
            "ja" to "jp",
            "fr" to "fr",
            "de" to "de",
            "es" to "es",
            "it" to "it",
            "pt" to "br",
            "ko" to "kr",
            "zh" to "cn",
            "nl" to "nl",
            "sv" to "se",
            "da" to "dk",
            "nb" to "no",
            "no" to "no",
            "fi" to "fi",
            "pl" to "pl",
            "ru" to "ru",
            "tr" to "tr",
            "id" to "id",
            "th" to "th",
            "vi" to "vn",
            "hi" to "in",
        )

        /** Countries offered in Settings › Charts region, by their ISO code. */
        val COUNTRIES: List<String> = (
            COUNTRY_BY_LANGUAGE.values +
                listOf("gb", "ca", "au", "ie", "nz", "in", "mx", "ar", "at", "ch", "be", "pt", "tw", "hk", "sg")
            ).distinct().sorted()

        fun countryFor(studyLanguage: String): String =
            COUNTRY_BY_LANGUAGE[ShowFilters.baseLanguage(studyLanguage)] ?: "us"

        /** The chart's Apple ids, in chart order. A one-entry chart is an object, not an array. */
        fun parseChart(json: String): List<String> {
            val feed = JSONObject(json).getJSONObject("feed")
            val entries = when (val entry = feed.opt("entry")) {
                is JSONArray -> (0 until entry.length()).map { entry.getJSONObject(it) }
                is JSONObject -> listOf(entry)
                else -> emptyList()
            }
            return entries.mapNotNull {
                it.optJSONObject("id")?.optJSONObject("attributes")?.optString("im:id")?.ifBlank { null }
            }
        }

        /** A lookup's results by Apple id. */
        fun parseLookup(json: String): Map<String, SearchResult> {
            val results = JSONObject(json).getJSONArray("results")
            return (0 until results.length()).map { results.getJSONObject(it) }.mapNotNull { r ->
                val id = r.optLong("collectionId", 0).takeIf { it > 0 } ?: return@mapNotNull null
                PodcastSearch.resultOf(r)?.let { id.toString() to it }
            }.toMap()
        }

        /** The looked-up shows in chart order, each with its rank in the chart as published. */
        fun ranked(ids: List<String>, shows: Map<String, SearchResult>): List<SearchResult> =
            ids.mapIndexedNotNull { i, id -> shows[id]?.copy(chartRank = i + 1) }.distinctBy { it.feedUrl }
    }
}
