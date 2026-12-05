package io.github.igarashitm.shadowcast.lookup

/**
 * A language lookups can be shown in. Gemini Nano always answers in English (its Prompt API is only
 * validated for English and Korean); other languages are translated on-device. [labels] replace the
 * answer's English field names; without them the names are translated too.
 */
data class LookupLanguage(
    val code: String,
    val nativeName: String,
    val englishName: String,
    val labels: Map<String, String>? = null,
) {
    val isEnglish: Boolean get() = code == ENGLISH.code

    /** How the language is listed, e.g. "日本語 (Japanese)". */
    val displayName: String get() = if (isEnglish) englishName else "$nativeName ($englishName)"

    companion object {
        val ENGLISH = LookupLanguage("en", "English", "English")
        val JAPANESE = LookupLanguage(
            "ja",
            "日本語",
            "Japanese",
            mapOf("Meaning" to "意味", "Nuance" to "ニュアンス", "Example" to "例文"),
        )
        val ALL = listOf(
            ENGLISH,
            JAPANESE,
            LookupLanguage("ko", "한국어", "Korean"),
            LookupLanguage("zh", "中文", "Chinese"),
            LookupLanguage("es", "Español", "Spanish"),
            LookupLanguage("pt", "Português", "Portuguese"),
            LookupLanguage("fr", "Français", "French"),
            LookupLanguage("de", "Deutsch", "German"),
            LookupLanguage("vi", "Tiếng Việt", "Vietnamese"),
        )

        fun of(code: String): LookupLanguage = ALL.firstOrNull { it.code == code } ?: ENGLISH
    }
}

/** A labelled line of a lookup answer, e.g. "Meaning: to learn how to do something". */
data class AnswerField(val label: String?, val value: String)

object LookupAnswer {
    private val LABEL = Regex(
        "^\\s*\\**\\s*(Meaning|Nuance|Example|Japanese|意味|ニュアンス|例文)\\s*\\**\\s*[:：]\\s*\\**\\s*(.*)$",
        RegexOption.IGNORE_CASE,
    )

    /** Labels a model asked in Japanese may write in Japanese (#83), read as the English ones. */
    private val JAPANESE_LABELS = mapOf("意味" to "Meaning", "ニュアンス" to "Nuance", "例文" to "Example")

    /**
     * Splits a model's answer into its fields; unlabelled lines continue the previous field. A
     * label may end in a full-width colon or be written in Japanese, as on-device models do.
     */
    fun parse(text: String): List<AnswerField> {
        val fields = ArrayList<AnswerField>()
        for (line in text.lines()) {
            if (line.isBlank()) continue
            val m = LABEL.find(line)
            if (m != null) {
                val label =
                    JAPANESE_LABELS[m.groupValues[1]]
                        ?: m.groupValues[1].lowercase().replaceFirstChar { it.uppercase() }
                fields += AnswerField(label, m.groupValues[2].trim().trimEnd('*').trim())
            } else if (fields.isEmpty()) {
                fields += AnswerField(null, line.trim())
            } else {
                val last = fields.last()
                fields[fields.size - 1] = last.copy(value = (last.value + " " + line.trim()).trim())
            }
        }
        return fields.filter { it.value.isNotEmpty() }
    }
}
