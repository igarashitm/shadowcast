package io.github.igarashitm.shadowcast.feed

/** A podcast feed as published, before it is merged into the library. */
data class ParsedFeed(
    val title: String,
    val author: String?,
    val description: String?,
    val link: String?,
    val artworkUrl: String?,
    val episodes: List<ParsedEpisode>,
    /** iTunes categories, subcategories after their parent, e.g. ["Education", "Language Learning"]. */
    val categories: List<String> = emptyList(),
    /** The channel's `<language>` as written, e.g. "en-us", or null when the feed doesn't say. */
    val language: String? = null,
    /** The show's `<podcast:person>` entries. */
    val persons: List<FeedPerson> = emptyList(),
)

data class ParsedEpisode(
    val guid: String?,
    val title: String,
    val description: String?,
    val publishedAt: Long?,
    val durationMs: Long?,
    val enclosure: Enclosure?,
    val artworkUrl: String?,
    val transcripts: List<TranscriptLink>,
    /** A Podcasting 2.0 `<podcast:chapters>` JSON file. */
    val chaptersUrl: String? = null,
    /** The episode's `<podcast:person>` entries. */
    val persons: List<FeedPerson> = emptyList(),
) {
    /**
     * Identity used to recognize the same episode across refreshes: the GUID when the feed has one,
     * otherwise the audio URL, otherwise title and date. Re-fetching a feed must never duplicate episodes.
     */
    val key: String
        get() = guid?.let { "guid:$it" }
            ?: enclosure?.url?.let { "url:$it" }
            ?: "title:$title@${publishedAt ?: 0}"
}

data class Enclosure(val url: String, val type: String?, val lengthBytes: Long?)

/** A Podcasting 2.0 `<podcast:transcript>` entry. */
data class TranscriptLink(val url: String, val type: String, val language: String?, val rel: String?)
