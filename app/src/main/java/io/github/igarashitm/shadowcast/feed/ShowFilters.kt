package io.github.igarashitm.shadowcast.feed

import java.util.Locale

/**
 * What the filters know about a show in a list: podcast search results (#52) or subscriptions
 * (#55). [language] is a base language code, or null when unknown; [releasedAt] and [explicit]
 * only come with search results, [hasTranscripts] only with subscriptions.
 */
data class ShowFacts(
    val language: String?,
    val categories: List<String>,
    val releasedAt: Long? = null,
    val explicit: Boolean = false,
    val hasTranscripts: Boolean = false,
)

/**
 * Which shows to list, for podcast search and the library alike. Filters combine and only hide
 * shows; the list keeps its order (Apple's, which blends relevance and popularity, or the
 * library's).
 *
 * Shows whose language isn't known (a short title the identifier couldn't place, a feed without
 * `<language>`, a subscription from before languages were stored) stay visible under any language:
 * hiding them would lose good shows over a guess.
 */
data class ShowFilters(
    /** Base language code, or null for every language. */
    val language: String? = null,
    val category: String? = null,
    val activeOnly: Boolean = false,
    val hideExplicit: Boolean = false,
    val hasTranscripts: Boolean = false,
) {
    val isEmpty: Boolean get() = this == ShowFilters()

    fun matches(facts: ShowFacts, nowMs: Long): Boolean =
        (language == null || facts.language == null || facts.language == language) &&
            (category == null || category in facts.categories) &&
            (!activeOnly || isActive(facts.releasedAt, nowMs)) &&
            (!hideExplicit || !facts.explicit) &&
            (!hasTranscripts || facts.hasTranscripts)

    /** The [items] that pass every filter, in their original order. */
    fun <T> apply(items: List<T>, nowMs: Long, facts: (T) -> ShowFacts): List<T> =
        items.filter { matches(facts(it), nowMs) }

    companion object {
        const val ACTIVE_DAYS = 90L

        /** Apple Podcasts' top-level categories, by their English names as search results carry them. */
        val TOP_LEVEL_CATEGORIES = listOf(
            "Arts",
            "Business",
            "Comedy",
            "Education",
            "Fiction",
            "Government",
            "Health & Fitness",
            "History",
            "Kids & Family",
            "Leisure",
            "Music",
            "News",
            "Religion & Spirituality",
            "Science",
            "Society & Culture",
            "Sports",
            "Technology",
            "True Crime",
            "TV & Film",
        )

        /**
         * Search's category chips: every top-level category, always and in the same place, so
         * filtering before a search works and the row doesn't jump when results come; then the
         * subcategories found in [shows], most common first.
         */
        fun searchCategories(shows: List<ShowFacts>): List<String> =
            TOP_LEVEL_CATEGORIES + categories(shows).filter { it !in TOP_LEVEL_CATEGORIES }

        fun isActive(releasedAt: Long?, nowMs: Long): Boolean =
            releasedAt?.let { nowMs - it <= ACTIVE_DAYS * 24 * 60 * 60 * 1000 } == true

        /** Category chips: the categories of [shows], most common first and in list order among equals. */
        fun categories(shows: List<ShowFacts>): List<String> {
            val counts = LinkedHashMap<String, Int>()
            for (category in shows.flatMap { it.categories }) counts[category] = (counts[category] ?: 0) + 1
            return counts.entries.sortedByDescending { it.value }.map { it.key }
        }

        /** Language chips: [studyLanguage] first, then the other languages of [shows], most common first. */
        fun languages(shows: List<ShowFacts>, studyLanguage: String): List<String> = (
            listOf(studyLanguage) +
                shows.mapNotNull { it.language }.groupingBy { it }.eachCount().entries
                    .sortedByDescending { it.value }.map { it.key }
            ).distinct()

        /** The base language of a tag as feeds write it: "en-US" and "EN_us" become "en". */
        fun baseLanguage(tag: String?): String? =
            tag?.trim()?.substringBefore('-')?.substringBefore('_')?.lowercase()?.ifEmpty { null }

        /** A language's name in [locale] (the device's by default, #64), e.g. "Japanese" for "ja" in English. */
        fun languageName(code: String, locale: Locale = Locale.getDefault()): String =
            Locale.forLanguageTag(code).getDisplayLanguage(locale).ifEmpty { code }
    }
}

/** Turns a language identifier's candidates into one language, or none when it isn't sure. */
object LanguageGuess {
    /** What the identifier calls text it can't place. */
    const val UNKNOWN = "und"

    /** Below this, titles like "Daily" or "Origins" are too short to trust. */
    const val MIN_CONFIDENCE = 0.6f

    /**
     * The most likely language of [candidates] (code to confidence), reduced to its base language
     * ("en-Latn" → "en"), or null when it is unknown or below [MIN_CONFIDENCE].
     */
    fun of(candidates: List<Pair<String, Float>>): String? {
        val (code, confidence) = candidates.maxByOrNull { it.second } ?: return null
        if (code == UNKNOWN || confidence < MIN_CONFIDENCE) return null
        return ShowFilters.baseLanguage(code)
    }

    /** What to identify for a search result: Apple's results carry a title and author, no description. */
    fun textOf(result: SearchResult): String = listOfNotNull(result.title, result.author).joinToString(". ")
}

/** What the filters know about a search result: the directory's language, else the one guessed for it. */
fun SearchResult.facts(guess: String?) = ShowFacts(language ?: guess, genres, releasedAt, explicit)

/**
 * A search as the Add podcast dialog shows it: Apple's [results] for [query] (blank before the
 * first search), the language guessed for each (by feed URL; missing while [detecting] or when
 * unknown), and the chosen [filters], which carry over from one search to the next.
 */
data class SearchPage(
    val query: String,
    val results: List<SearchResult>,
    val languages: Map<String, String?>,
    val filters: ShowFilters,
    val studyLanguage: String,
    val nowMs: Long,
    val detecting: Boolean = false,
    /** The category whose top chart [results] are, when browsing with nothing typed (#53), and its country. */
    val chart: ChartPage? = null,
) {
    private val facts: List<ShowFacts> get() = results.map { it.facts(languages[it.feedUrl]) }

    /**
     * The results the filters let through. A chart is already its category's, so the category
     * filter doesn't apply to it (Apple may list a show only under a subcategory, e.g. Books).
     */
    val shown: List<SearchResult>
        get() = (if (chart != null) filters.copy(category = null) else filters)
            .apply(results, nowMs) { it.facts(languages[it.feedUrl]) }

    val categories: List<String> get() = ShowFilters.searchCategories(facts)

    val languageChoices: List<String> get() = ShowFilters.languages(facts, studyLanguage)

    /** Every result is hidden by the filters (rather than the search finding nothing), for the empty state. */
    val hiddenByFilters: Boolean get() = results.isNotEmpty() && shown.isEmpty()

    /**
     * What choosing [filters] does to the top chart (#53). With nothing typed or searched ([typed]
     * false and no [query]) a category shows its chart, and clearing the category goes back to an
     * empty page; a search's results stay, only filtered.
     */
    fun chartChange(filters: ShowFilters, typed: Boolean): ChartChange {
        if (typed || query.isNotEmpty()) return ChartChange.Keep
        val category = filters.category
        return when {
            category != null && category != chart?.category -> ChartChange.Show(category)
            category == null && chart != null -> ChartChange.Clear
            else -> ChartChange.Keep
        }
    }
}

/** What a change of filters does to the top chart ([SearchPage.chartChange]). */
sealed interface ChartChange {
    data class Show(val category: String) : ChartChange

    data object Clear : ChartChange

    data object Keep : ChartChange
}

/** Which chart a [SearchPage] shows: [category]'s top shows in [country] (an ISO code). */
data class ChartPage(val category: String, val country: String)
