package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.db.PodcastWithCount

/** What the Podcasts tab sorts subscriptions by. */
enum class PodcastOrder(val ascendingByDefault: Boolean) {
    Title(true),
    Subscribed(false),
    Category(true),
    Updated(false),
}

/** The Podcasts tab's order and direction, saved app-wide. */
data class PodcastSort(val order: PodcastOrder = PodcastOrder.Title, val ascending: Boolean = order.ascendingByDefault)

/** A run of subscriptions under one header: a primary category when sorted by category, else the whole list. */
data class PodcastSection(val category: String?, val podcasts: List<PodcastWithCount>, val grouped: Boolean)

/**
 * Sorts subscriptions for the Podcasts tab. Titles compare with [collator] (the device locale's,
 * ignoring case, so Japanese titles sort sensibly), and categories by their shown name
 * ([categoryName]). Descending reverses only the primary order: by category, the groups reverse
 * and titles stay A→Z inside each. Shows with no category or no episodes stay last either way.
 */
object PodcastSorting {
    fun sections(
        podcasts: List<PodcastWithCount>,
        sort: PodcastSort,
        collator: Comparator<in String>,
        primary: (PodcastWithCount) -> String?,
        categoryName: (String) -> String,
    ): List<PodcastSection> {
        val byTitle = compareBy(collator) { p: PodcastWithCount -> p.podcast.title }
        fun directed(key: (PodcastWithCount) -> Long?): List<PodcastWithCount> {
            val (keyed, missing) = podcasts.partition { key(it) != null }
            val primaryOrder = compareBy<PodcastWithCount> { key(it) ?: 0 }
            return keyed.sortedWith((if (sort.ascending) primaryOrder else primaryOrder.reversed()).then(byTitle)) +
                missing.sortedWith(byTitle)
        }
        return when (sort.order) {
            PodcastOrder.Title -> {
                val titles = if (sort.ascending) byTitle else byTitle.reversed()
                listOf(PodcastSection(null, podcasts.sortedWith(titles), grouped = false))
            }

            PodcastOrder.Subscribed ->
                listOf(PodcastSection(null, directed { it.podcast.subscribedAt }, grouped = false))

            PodcastOrder.Updated ->
                listOf(PodcastSection(null, directed { it.latestPublishedAt }, grouped = false))

            PodcastOrder.Category -> {
                val groups = podcasts.groupBy(primary)
                val names = compareBy(collator, categoryName)
                val order = groups.keys.filterNotNull().sortedWith(if (sort.ascending) names else names.reversed())
                val all: List<String?> = order + if (null in groups) listOf(null) else emptyList()
                all.map { category ->
                    PodcastSection(category, groups.getValue(category).sortedWith(byTitle), grouped = true)
                }
            }
        }
    }

    /**
     * The category chips: each primary category with how many shows it has, by count and then
     * name. None when fewer than two categories, since one chip filters nothing.
     */
    fun chips(
        primaries: List<String?>,
        collator: Comparator<in String>,
        categoryName: (String) -> String,
    ): List<Pair<String, Int>> {
        val counts = primaries.filterNotNull().groupingBy { it }.eachCount()
        if (counts.size < 2) return emptyList()
        return counts.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> {
                    it.value
                }.thenBy(collator) { categoryName(it.key) },
            )
            .map { it.key to it.value }
    }
}
