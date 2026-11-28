package io.github.igarashitm.shadowcast.feed

import java.util.Locale

/**
 * Which search results to show (#52), from data that arrives with Apple's results plus an
 * on-device language guess. The filters only hide results; Apple's order, which already blends
 * relevance and popularity, is kept.
 *
 * Results whose language couldn't be told ([LanguageGuess.UNKNOWN]: short titles, mixed text) stay
 * visible under any language: hiding them would lose good shows over a guess.
 */
data class SearchFilters(
    /** BCP-47 language code, or null for every language. */
    val language: String? = null,
    val category: String? = null,
    val activeOnly: Boolean = false,
    val hideExplicit: Boolean = false,
) {
    val isEmpty: Boolean get() = this == SearchFilters()

    /** The results that pass every filter, in their original order. [languages] maps feed URLs to guesses. */
    fun apply(results: List<SearchResult>, languages: Map<String, String?>, nowMs: Long): List<SearchResult> =
        results.filter { r ->
            (language == null || languages[r.feedUrl].let { it == null || it == language }) &&
                (category == null || category in r.genres) &&
                (!activeOnly || isActive(r, nowMs)) &&
                (!hideExplicit || !r.explicit)
        }

    /** The active filters in words, for the empty state, e.g. "English, Technology, active". */
    fun describe(languageName: (String) -> String): String = listOfNotNull(
        language?.let(languageName),
        category,
        "active in the last 3 months".takeIf { activeOnly },
        "no explicit shows".takeIf { hideExplicit },
    ).joinToString(", ")

    companion object {
        const val ACTIVE_DAYS = 90L

        fun isActive(result: SearchResult, nowMs: Long): Boolean =
            result.releasedAt?.let { nowMs - it <= ACTIVE_DAYS * 24 * 60 * 60 * 1000 } == true

        /**
         * Category chips: the genres in [results], most common first and in Apple's order among
         * equals, so the chips match what this search found.
         */
        fun categories(results: List<SearchResult>): List<String> {
            val counts = LinkedHashMap<String, Int>()
            for (genre in results.flatMap { it.genres }) counts[genre] = (counts[genre] ?: 0) + 1
            return counts.entries.sortedByDescending { it.value }.map { it.key }
        }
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
        return code.substringBefore('-').lowercase()
    }

    /** What to identify for a search result: Apple's results carry a title and author, no description. */
    fun textOf(result: SearchResult): String = listOfNotNull(result.title, result.author).joinToString(". ")
}

/**
 * A search as the Add podcast dialog shows it: Apple's [results], the language guessed for each
 * (by feed URL; missing while [detecting] or when unknown), and the chosen [filters].
 */
data class SearchPage(
    val query: String,
    val results: List<SearchResult>,
    val languages: Map<String, String?>,
    val filters: SearchFilters,
    val studyLanguage: String,
    val nowMs: Long,
    val detecting: Boolean = false,
) {
    val shown: List<SearchResult> get() = filters.apply(results, languages, nowMs)

    val categories: List<String> get() = SearchFilters.categories(results)

    /** The study language first, then the other languages found, most common first. */
    val languageChoices: List<String>
        get() = (
            listOf(studyLanguage) +
                languages.values.filterNotNull().groupingBy { it }.eachCount().entries
                    .sortedByDescending { it.value }.map { it.key }
            ).distinct()

    /** Every result is hidden by the filters (rather than the search finding nothing), for the empty state. */
    val hiddenByFilters: Boolean get() = results.isNotEmpty() && shown.isEmpty()

    companion object {
        /** A language's English name, e.g. "Japanese" for "ja". */
        fun languageName(code: String): String =
            Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifEmpty { code }
    }
}
