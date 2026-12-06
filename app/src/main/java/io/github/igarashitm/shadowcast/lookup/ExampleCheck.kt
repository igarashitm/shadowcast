package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.dictionary.DictionaryLookup
import io.github.igarashitm.shadowcast.dictionary.Lemmatizer
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.language.WordForm

/**
 * Whether a model's example sentence uses the expression it should show, in any of its forms: a
 * small model sometimes writes an explanation in the Example field instead. English matches word
 * by word, each in any form the lemmatizer relates ("got the hang of it" uses "get the hang of");
 * Japanese contains the expression, its dictionary form, or its first word's stem (食べ for 食べる).
 */
object ExampleCheck {
    /** Whether [example] uses [expression]; [lemmas] adds the forms a dictionary's form table knows (irregular verbs). */
    fun uses(
        example: String,
        expression: String,
        language: String,
        forms: List<WordForm> = emptyList(),
        lemmas: (String) -> Collection<String> = { emptyList() },
    ): Boolean {
        if (language == Languages.JAPANESE) {
            val wanted = listOfNotNull(
                expression.trim(),
                forms.takeIf { it.isNotEmpty() }?.let { f ->
                    f.dropLast(1).joinToString("") { it.surface } +
                        (f.last().base ?: f.last().surface)
                },
                forms.firstOrNull()?.surface,
            ).filter { it.isNotEmpty() }
            return wanted.any { example.contains(it) }
        }
        val phrase = DictionaryLookup.words(expression).map { forms(it, lemmas) }
        if (phrase.isEmpty()) return true
        val words = DictionaryLookup.words(example).map { forms(it, lemmas) }
        return (0..words.size - phrase.size).any { start ->
            phrase.indices.all { i -> phrase[i].any { it in words[start + i] } }
        }
    }

    private fun forms(word: String, lemmas: (String) -> Collection<String>): Set<String> =
        (Lemmatizer.english(word) + word.lowercase() + lemmas(word.lowercase())).toSet()
}
