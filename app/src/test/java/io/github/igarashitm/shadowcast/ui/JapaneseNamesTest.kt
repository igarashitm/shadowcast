package io.github.igarashitm.shadowcast.ui

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Japanese interface keeps model names in English, as the owner's review asked (#64): they are
 * proper nouns. The Parakeet tiers are bracketed inside a sentence (「High accuracy」モデル) so they
 * don't run into the text around them (full-width parentheses set them off too), and stay as they are where
 * they stand alone.
 */
class JapaneseNamesTest {
    private val english = StringResources.texts("values")
    private val japanese = StringResources.texts("values-ja")
    private val names = listOf("Parakeet", "Gemini Nano", "Hugging Face")
    private val tiers = listOf("High accuracy", "Standard")

    private fun hasJapanese(text: String) = text.any { Character.UnicodeScript.of(it.code) in JAPANESE_SCRIPTS }

    @Test
    fun modelNamesStayInEnglish() {
        for ((name, text) in english) {
            val translated = japanese[name] ?: continue
            for (model in names.filter { it in text }) {
                assertTrue("$name: $translated keeps $model", model in translated)
            }
        }
    }

    @Test
    fun tierNamesAreBracketedInsideJapaneseSentences() {
        for ((name, text) in japanese.filter { hasJapanese(it.value) }) {
            for (tier in tiers) {
                val bare = Regex("(?<![「（])\\b${Regex.escape(tier)}\\b(?![」）])")
                assertTrue("$name: $text brackets $tier", !bare.containsMatchIn(text))
            }
        }
    }

    private companion object {
        val JAPANESE_SCRIPTS = setOf(
            Character.UnicodeScript.HIRAGANA,
            Character.UnicodeScript.KATAKANA,
            Character.UnicodeScript.HAN,
        )
    }
}
