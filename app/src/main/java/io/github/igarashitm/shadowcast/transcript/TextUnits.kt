package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.language.Languages
import java.text.Normalizer

/**
 * What texts are compared in, per language: English in words ([TextAnchors.normalize]), Japanese
 * in characters, as Japanese has no spaces between words and its error rate is counted per
 * character (CER). Japanese text is NFKC-normalized first, so full-width and half-width forms
 * (１/1, ｶ/カ) are equal, and punctuation and spaces are dropped. Kanji numerals and digits
 * (三/3) are not unified, nor katakana and Latin spellings of loanwords; the benchmark report says
 * so.
 */
fun interface TextUnits {
    fun of(text: String): List<String>

    companion object {
        val WORDS = TextUnits(TextAnchors::normalize)

        val CHARACTERS = TextUnits { text ->
            val normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase()
            val out = ArrayList<String>(normalized.length)
            var i = 0
            while (i < normalized.length) {
                val cp = normalized.codePointAt(i)
                if (Character.isLetterOrDigit(cp)) out += String(Character.toChars(cp))
                i += Character.charCount(cp)
            }
            out
        }

        /** The units [language] is compared in: characters for Japanese (and Chinese), words otherwise. */
        fun forLanguage(language: String): TextUnits = if (language in CHARACTER_LANGUAGES) CHARACTERS else WORDS

        private val CHARACTER_LANGUAGES = setOf(Languages.JAPANESE, "zh")
    }
}
