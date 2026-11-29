package io.github.igarashitm.shadowcast.data

/** Which of a podcast's episodes its page lists. */
enum class EpisodeFilter {
    All,

    /** Not finished: new and half-listened episodes. */
    Unplayed,

    /** Finished, or marked played. */
    Played,
}

/** The order of a podcast's page, saved per podcast. */
enum class EpisodeSort { NewestFirst, OldestFirst }

/**
 * A podcast page's episode list. Episodes without a publication date go last either way; episodes
 * with the same date keep the order they came in (the database's, newest added first) when newest
 * comes first, and the reverse otherwise.
 */
object EpisodeListing {
    fun of(episodes: List<Episode>, filter: EpisodeFilter, sort: EpisodeSort): List<Episode> {
        val shown = when (filter) {
            EpisodeFilter.All -> episodes
            EpisodeFilter.Unplayed -> episodes.filter { it.playedAt == null }
            EpisodeFilter.Played -> episodes.filter { it.playedAt != null }
        }
        return when (sort) {
            EpisodeSort.NewestFirst -> shown.sortedWith(compareBy(nullsLast(reverseOrder())) { it.publishedAt })
            EpisodeSort.OldestFirst -> shown.asReversed().sortedWith(compareBy(nullsLast()) { it.publishedAt })
        }
    }
}
