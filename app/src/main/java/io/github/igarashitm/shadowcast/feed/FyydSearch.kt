package io.github.igarashitm.shadowcast.feed

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Searches fyyd (api.fyyd.de, #71): no key, and unlike Apple it matches descriptions and parts of
 * words ("softw"), and says each show's language. Only the search words are sent.
 */
class FyydSearch(private val client: OkHttpClient, private val endpoint: String = ENDPOINT) : PodcastDirectory {
    override val directory = Directory.Fyyd

    override suspend fun search(query: String): List<SearchResult> {
        val url = endpoint.toHttpUrl().newBuilder()
            .addQueryParameter("term", query.trim())
            .addQueryParameter("count", COUNT.toString())
            .build()
        val text = client.directoryGet(Request.Builder().url(url).build())
        return parseAnswer { parse(text) }
    }

    companion object {
        private const val ENDPOINT = "https://api.fyyd.de/0.2/search/podcast"
        private const val COUNT = 100

        fun parse(json: String): List<SearchResult> {
            val data = JSONObject(json).optJSONArray("data") ?: return emptyList()
            return (0 until data.length()).map { data.getJSONObject(it) }.mapNotNull { p ->
                val feed = p.optString("xmlURL").ifBlank { null } ?: return@mapNotNull null
                val categories = p.optJSONArray("categories")
                SearchResult(
                    title = p.optString("title").ifBlank { null },
                    author = p.optString("author").ifBlank { null },
                    feedUrl = feed,
                    artworkUrl = p.optString("imgURL").ifBlank { null },
                    episodeCount = p.optInt("episode_count", 0).takeIf { it > 0 },
                    genres = (0 until (categories?.length() ?: 0)).mapNotNull { CATEGORIES[categories?.optInt(it)] },
                    releasedAt = p.optString("lastpub").ifBlank { null }?.let(FeedValues::parseDate),
                    language = ShowFilters.baseLanguage(p.optString("language").ifBlank { null }),
                )
            }.distinctBy { it.feedUrl }
        }

        /** fyyd's category ids, which follow Apple's categories and their English names. */
        private val CATEGORIES = mapOf(
            100 to "Arts",
            102 to "Books",
            103 to "Design",
            104 to "Fashion & Beauty",
            105 to "Food",
            106 to "Performing Arts",
            107 to "Visual Arts",
            108 to "Business",
            109 to "Careers",
            110 to "Entrepreneurship",
            111 to "Investing",
            112 to "Management",
            113 to "Marketing",
            114 to "Non-profit",
            115 to "Comedy",
            116 to "Comedy Interviews",
            117 to "Improv",
            118 to "Standup",
            119 to "Education",
            120 to "Courses",
            121 to "How to",
            122 to "Language Learning",
            123 to "Self Improvement",
            124 to "Fiction",
            125 to "Comedy Fiction",
            126 to "Drama",
            127 to "Science Fiction",
            128 to "Government",
            129 to "History",
            130 to "Health & Fitness",
            131 to "Alternative Health",
            132 to "Fitness",
            133 to "Medicine",
            134 to "Mental Health",
            135 to "Nutrition",
            136 to "Sexuality",
            137 to "Kids & Family",
            138 to "Education for Kids",
            139 to "Parenting",
            140 to "Pets & Animals",
            141 to "Stories for Kids",
            142 to "Leisure",
            143 to "Animation & Manga",
            144 to "Automotive",
            145 to "Aviation",
            146 to "Crafts",
            147 to "Games",
            148 to "Hobbies",
            149 to "Home & Garden",
            150 to "Video Games",
            151 to "Music",
            152 to "Music Commentary",
            153 to "Music History",
            154 to "Music Interviews",
            155 to "News",
            156 to "Business News",
            157 to "Daily News",
            158 to "Entertainment News",
            159 to "News Commentary",
            160 to "Politics",
            161 to "Sports News",
            162 to "Tech News",
            163 to "Religion & Spirituality",
            164 to "Buddhism",
            165 to "Christianity",
            166 to "Hinduism",
            167 to "Islam",
            168 to "Judaism",
            169 to "Religion",
            170 to "Spirituality",
            171 to "Science",
            172 to "Astronomy",
            173 to "Chemistry",
            174 to "Earth Sciences",
            175 to "Life Sciences",
            176 to "Mathematics",
            177 to "Natural Sciences",
            178 to "Nature",
            179 to "Physics",
            180 to "Social Sciences",
            181 to "Society & Culture",
            182 to "Documentary",
            183 to "Personal Journals",
            184 to "Philosophy",
            185 to "Places & Travel",
            186 to "Relationships",
            187 to "Sports",
            188 to "Baseball",
            189 to "Basketball",
            190 to "Cricket",
            191 to "Fantasy Sports",
            192 to "Football",
            193 to "Golf",
            194 to "Hockey",
            195 to "Rugby",
            196 to "Running",
            197 to "Soccer",
            198 to "Swimming",
            199 to "Tennis",
            200 to "Volleyball",
            201 to "Wilderness",
            202 to "Wrestling",
            203 to "Technology",
            204 to "True Crime",
            205 to "TV & Film",
            206 to "After Shows",
            207 to "Film History",
            208 to "Film Interviews",
            209 to "Film Reviews",
            210 to "TV Reviews",
        )
    }
}
