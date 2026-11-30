package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.db.PodcastWithCount
import io.github.igarashitm.shadowcast.feed.AppleCategories
import io.github.igarashitm.shadowcast.feed.ShowFacts
import io.github.igarashitm.shadowcast.feed.ShowFilters

/** The subscription's primary category ([AppleCategories.primary]), which the Podcasts tab groups and filters by. */
val PodcastWithCount.primaryCategory: String?
    get() = AppleCategories.primary(podcast.categories?.split(", ").orEmpty())

/**
 * What the filters know about a subscription: its feed's language, its primary category only, so
 * a show counts under one chip, and whether it links transcripts.
 */
fun PodcastWithCount.facts() = ShowFacts(
    language = ShowFilters.baseLanguage(podcast.language),
    categories = listOfNotNull(primaryCategory),
    hasTranscripts = hasTranscripts,
)

/**
 * The Podcasts tab with its filters (#55), the same filters as podcast search ([ShowFilters]),
 * and its order. A chosen category no subscription has any more (after an unsubscribe) falls
 * back to all.
 */
data class LibraryPage(
    val podcasts: List<PodcastWithCount>,
    /** The filters as chosen and saved; [filters] are the ones in effect. */
    val requested: ShowFilters,
    val studyLanguage: String,
    val sort: PodcastSort = PodcastSort(),
) {
    private val facts: List<ShowFacts> get() = podcasts.map { it.facts() }

    val filters: ShowFilters = requested.copy(
        category = requested.category?.takeIf { c -> podcasts.any { it.primaryCategory == c } },
    )

    val shown: List<PodcastWithCount> get() = filters.apply(podcasts, 0) { it.facts() }

    /** Each subscription's primary category, for the chips with their counts ([PodcastSorting.chips]). */
    val primaries: List<String?> get() = podcasts.map { it.primaryCategory }

    val languageChoices: List<String> get() = ShowFilters.languages(facts, studyLanguage)

    /** Some podcast links transcripts, so the chip can find something. */
    val anyTranscripts: Boolean get() = podcasts.any { it.hasTranscripts }

    val hiddenByFilters: Boolean get() = podcasts.isNotEmpty() && shown.isEmpty()
}
