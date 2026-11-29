package io.github.igarashitm.shadowcast.feed

/**
 * What the Add podcast dialog shows of a feed before subscribing: the show and its [latest]
 * episodes, newest first. Nothing of it is saved; subscribing reuses the fetched feed.
 */
data class PodcastPreview(
    val title: String,
    val author: String?,
    val description: String?,
    val artworkUrl: String?,
    /** Some episode links a publisher transcript (`<podcast:transcript>`, timed or not). */
    val hasTranscripts: Boolean,
    val episodeCount: Int,
    val latest: List<Episode>,
) {
    data class Episode(val title: String, val publishedAt: Long?, val durationMs: Long?)

    companion object {
        const val LATEST = 10

        fun of(feed: ParsedFeed): PodcastPreview = PodcastPreview(
            title = feed.title,
            author = feed.author,
            description = feed.description,
            artworkUrl = feed.artworkUrl,
            hasTranscripts = feed.episodes.any { it.transcripts.isNotEmpty() },
            episodeCount = feed.episodes.size,
            latest = feed.episodes
                .sortedWith(compareBy(nullsLast(reverseOrder())) { it.publishedAt })
                .take(LATEST)
                .map { Episode(it.title, it.publishedAt, it.durationMs) },
        )
    }
}
