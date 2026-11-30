package io.github.igarashitm.shadowcast.feed

import java.net.URI

/**
 * Combines the directories' answers to one search (#71) into one list, as each answer arrives.
 *
 * A show is the same when its feed address is, after normalizing what directories write
 * differently: http or https, a `www.`, the host's case and a trailing slash. Each directory's
 * order counts by reciprocal rank (1 / ([RANK_OFFSET] + rank)), summed over the directories that
 * found the show, so a show several directories found ranks higher and the rest interleave by
 * their own directory's rank. The offset keeps a directory's first few results from dominating,
 * so a second directory's answer moves the list only a little.
 */
object SearchMerge {
    const val RANK_OFFSET = 10

    fun merge(answers: Map<Directory, List<SearchResult>>): List<SearchResult> {
        class Found(val key: String) {
            val hits = mutableListOf<Pair<Directory, SearchResult>>()
            var score = 0.0
            var firstRank = Int.MAX_VALUE
        }
        val shows = LinkedHashMap<String, Found>()
        for (directory in Directory.entries) {
            val results = answers[directory] ?: continue
            val seen = HashSet<String>()
            results.forEachIndexed { rank, result ->
                val key = key(result.feedUrl)
                if (!seen.add(key)) return@forEachIndexed
                val show = shows.getOrPut(key) { Found(key) }
                show.hits += directory to result
                show.score += 1.0 / (RANK_OFFSET + rank)
                show.firstRank = minOf(show.firstRank, rank)
            }
        }
        return shows.values
            .sortedWith(compareByDescending<Found> { it.score }.thenBy { it.firstRank })
            .map { show -> combine(show.hits) }
    }

    /** The feed address as a key: normalized ([FeedUrls]) and without the differences that don't matter. */
    fun key(feedUrl: String): String {
        val normalized = FeedUrls.normalize(feedUrl) ?: return feedUrl.trim()
        return try {
            val uri = URI(normalized)
            val host = uri.host.lowercase().removePrefix("www.")
            val port = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
            val path = uri.rawPath.orEmpty().trimEnd('/')
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            "$host$port$path$query"
        } catch (_: Exception) {
            normalized
        }
    }

    /** One show from every directory's view of it, preferring the earlier directory's text. */
    private fun combine(hits: List<Pair<Directory, SearchResult>>): SearchResult {
        val results = hits.map { it.second }
        val first = results.first()
        return first.copy(
            title = results.firstNotNullOfOrNull { it.title },
            author = results.firstNotNullOfOrNull { it.author },
            artworkUrl = results.firstNotNullOfOrNull { it.artworkUrl },
            episodeCount = results.mapNotNull { it.episodeCount }.maxOrNull(),
            genres = results.flatMap { it.genres }.distinct(),
            releasedAt = results.mapNotNull { it.releasedAt }.maxOrNull(),
            explicit = results.any { it.explicit },
            language = results.firstNotNullOfOrNull { it.language },
            foundBy = hits.map { it.first },
        )
    }
}
