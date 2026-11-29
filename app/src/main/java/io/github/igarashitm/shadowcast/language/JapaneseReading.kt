package io.github.igarashitm.shadowcast.language

/**
 * Readings for Japanese lookups (#62), shown in hiragana after the expression: 行動(こうどう).
 * Kuromoji gives readings in katakana per morpheme; a selection of several words gets one reading
 * for the whole of it. An expression written in kana alone needs no reading.
 */
object JapaneseReading {
    private const val KATAKANA_TO_HIRAGANA = 0x60

    /** [text] with katakana turned into hiragana; the long-vowel mark and everything else stay. */
    fun hiragana(text: String): String = buildString(text.length) {
        for (c in text) append(if (c in 'ァ'..'ヶ') c - KATAKANA_TO_HIRAGANA else c)
    }

    /** Whether [text] is kana only (hiragana, katakana, the long-vowel mark), so a reading adds nothing. */
    fun isKana(text: String): Boolean =
        text.isNotEmpty() && text.all { it in 'ぁ'..'ゖ' || it in 'ァ'..'ヺ' || it == 'ー' || it == '・' }

    /** The hiragana reading of [forms] (the selection's morphemes), or null when any is unknown or it's all kana. */
    fun of(expression: String, forms: List<WordForm>): String? {
        val trimmed = expression.trim { !it.isLetterOrDigit() }
        val words = forms.filter { form -> form.surface.any { it.isLetterOrDigit() } }
        if (trimmed.isEmpty() || isKana(trimmed) || words.isEmpty()) return null
        val unknown = words.any { form ->
            form.reading == null && form.surface.any { c -> c.isLetter() && !isKana(c.toString()) }
        }
        if (unknown) return null
        return hiragana(words.joinToString("") { it.reading ?: it.surface }).takeIf { it != trimmed }
    }

    /** [text] with its reading after it, "行動(こうどう)", or [text] alone without one. */
    fun withReading(text: String, reading: String?): String = reading?.let { "$text($it)" } ?: text
}
