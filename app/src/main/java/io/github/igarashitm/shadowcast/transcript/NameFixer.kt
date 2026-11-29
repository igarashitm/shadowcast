package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.language.Languages

/** Corrects names in recognized segments, by the rules of one language ([NameFixers]). */
interface NameFixer {
    val isEmpty: Boolean

    /** [segment] with names corrected, and what was changed. Word times and indices are kept. */
    fun correct(segment: TranscriptSegment): Pair<TranscriptSegment, List<NameCorrector.Change>>
}

/**
 * Name correction per language (#22, #45, #63): English matches sound-alike spellings
 * ([NameCorrector]), Japanese matches readings ([JapaneseNameCorrector]); other languages have
 * none, as an English matcher would "fix" ordinary words into names there (#59).
 */
object NameFixers {
    val LANGUAGES = setOf(Languages.ENGLISH, Languages.JAPANESE)

    /** The names in [texts] (the episode's and its podcast's metadata) that [language]'s matcher looks for. */
    fun namesIn(texts: List<String>, language: String): List<String> = when (language) {
        Languages.ENGLISH -> NameCorrector.namesIn(texts)
        Languages.JAPANESE -> JapaneseNameCorrector.namesIn(texts).map { it.surface }
        else -> emptyList()
    }

    /** A matcher for [names] in [language], or null when there are none or the language has no matcher. */
    fun create(names: List<String>, language: String, common: () -> Set<String>): NameFixer? = when (language) {
        Languages.ENGLISH -> NameCorrector(names, common())
        Languages.JAPANESE -> JapaneseNameCorrector.forNames(names)
        else -> null
    }?.takeIf { !it.isEmpty }
}
