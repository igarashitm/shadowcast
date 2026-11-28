package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.db.PodcastWithCount
import io.github.igarashitm.shadowcast.feed.ShowFacts
import io.github.igarashitm.shadowcast.feed.ShowFilters

/** What the filters know about a subscription: its feed's language and categories, and whether it links transcripts. */
fun PodcastWithCount.facts() = ShowFacts(
    language = ShowFilters.baseLanguage(podcast.language),
    categories = podcast.categories?.split(", ")?.filter { it.isNotBlank() }.orEmpty(),
    hasTranscripts = hasTranscripts,
)

/** The Podcasts tab with its filters (#55), the same filters as podcast search ([ShowFilters]). */
data class LibraryPage(val podcasts: List<PodcastWithCount>, val filters: ShowFilters, val studyLanguage: String) {
    private val facts: List<ShowFacts> get() = podcasts.map { it.facts() }

    val shown: List<PodcastWithCount> get() = filters.apply(podcasts, 0) { it.facts() }

    val categories: List<String> get() = ShowFilters.categories(facts)

    val languageChoices: List<String> get() = ShowFilters.languages(facts, studyLanguage)

    /** Some podcast links transcripts, so the chip can find something. */
    val anyTranscripts: Boolean get() = podcasts.any { it.hasTranscripts }

    val hiddenByFilters: Boolean get() = podcasts.isNotEmpty() && shown.isEmpty()
}
