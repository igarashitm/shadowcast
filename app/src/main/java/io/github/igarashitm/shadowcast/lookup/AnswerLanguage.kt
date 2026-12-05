package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.feed.LanguageIdentifier
import kotlinx.coroutines.CancellationException

/**
 * Whether a model's answer is in the language it was asked for (#83). Small on-device models
 * asked for Japanese sometimes answer in Chinese or English (#73), so the lookup checks the
 * meaning before showing it, and translates it instead when the check fails.
 *
 * Japanese, Korean and Chinese are told by their scripts ([byScript]): Japanese has kana, Korean
 * Hangul, Chinese Han without either. Languages written in Latin letters go to [identifier], the
 * app's on-device language identification; without one, or when it can't tell, the answer is
 * taken as asked.
 */
class AnswerLanguage(private val identifier: LanguageIdentifier? = null) {
    /** The check's verdict: [matches], or the [language] the text seems to be in instead (null if unknown). */
    data class Verdict(val matches: Boolean, val language: String?)

    suspend fun check(text: String, asked: LookupLanguage): Verdict {
        byScript(text, asked.code)?.let { matches ->
            return Verdict(matches, if (matches) asked.code else scriptLanguage(text) ?: identify(text))
        }
        val identified = scriptLanguage(text) ?: identify(text) ?: return Verdict(true, null)
        return Verdict(identified == asked.code, identified)
    }

    private suspend fun identify(text: String): String? = identifier?.let {
        try {
            it.candidates(text).maxByOrNull { (_, confidence) -> confidence }?.first
                ?.substringBefore('-')?.takeIf { code -> code != UNDETERMINED }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val UNDETERMINED = "und"
        private val CJK = listOf("ja", "ko", "zh")
        private val KANA = setOf(Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA)

        private fun scripts(text: String): Set<Character.UnicodeScript> =
            text.codePoints().toArray().map { Character.UnicodeScript.of(it) }.toSet()

        /** For a language told by its script, whether [text] is written in it; null for the others. */
        fun byScript(text: String, language: String): Boolean? {
            val scripts = scripts(text)
            return when (language) {
                "ja" -> scripts.any { it in KANA }

                "ko" -> Character.UnicodeScript.HANGUL in scripts

                "zh" -> Character.UnicodeScript.HAN in scripts && scripts.none { it in KANA } &&
                    Character.UnicodeScript.HANGUL !in scripts

                else -> null
            }
        }

        /** The CJK language [text] is written in, by its script; null for text without those scripts. */
        private fun scriptLanguage(text: String): String? = CJK.firstOrNull { code -> byScript(text, code) ?: false }
    }
}
