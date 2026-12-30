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
            mapOf("Meaning" to "意味", "Example" to "例文"),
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

    /** The fields of an answer, as [LookupAnswer.read] keeps them, and the labels of the repeats it [dropped]. */
    data class Read(val fields: List<AnswerField>, val dropped: List<String>)

    private val ANSWER_FIELDS = setOf("Meaning", "Example")

    /** Not asked for any more, as it was too vague to help; a model may still write it. */
    private const val NUANCE = "Nuance"

    private val LABELS = listOf("Meaning", NUANCE, "Example", "Japanese") + JAPANESE_LABELS.keys

    /**
     * Splits a model's answer into its fields; unlabelled lines continue the previous field. A
     * label may end in a full-width colon or be written in Japanese, as on-device models do.
     */
    fun parse(text: String): List<AnswerField> = read(text).fields

    /**
     * Like [parse], keeping each field's first occurrence: small on-device models sometimes write
     * the answer twice, or again with the labels in the other language. A repeat of a filled field
     * is dropped with its continuation lines, whichever language its label is in, and once Meaning
     * and Example are both filled the next label ends the answer. A nuance is left out the same
     * way, but isn't a repeat.
     */
    fun read(text: String): Read {
        val fields = ArrayList<AnswerField>()
        val dropped = ArrayList<String>()
        var skipping = false
        var ended = false
        for (line in text.lines()) {
            if (line.isBlank() || ended) continue
            val m = LABEL.find(line)
            if (m != null) {
                val label =
                    JAPANESE_LABELS[m.groupValues[1]]
                        ?: m.groupValues[1].lowercase().replaceFirstChar { it.uppercase() }
                if (label == NUANCE) {
                    skipping = true
                    continue
                }
                val filled = fields.filter { it.value.isNotEmpty() }.mapNotNull { it.label }.toSet()
                if (filled.containsAll(ANSWER_FIELDS)) {
                    dropped += label
                    ended = true
                    continue
                }
                if (label in filled) {
                    dropped += label
                    skipping = true
                    continue
                }
                skipping = false
                fields.removeAll { it.label == label }
                fields += AnswerField(label, m.groupValues[2].trim().trimEnd('*').trim())
            } else if (skipping) {
                continue
            } else if (fields.isEmpty()) {
                fields += AnswerField(null, line.trim())
            } else {
                val last = fields.last()
                fields[fields.size - 1] = last.copy(value = (last.value + " " + line.trim()).trim())
            }
        }
        return Read(fields.filter { it.value.isNotEmpty() }, dropped)
    }

    /**
     * [text], an answer still streaming, without a last line that may yet turn out to be a label
     * ("Mean", "**Nuance"), which would otherwise show as text until its colon arrives.
     */
    fun withoutPartialLabel(text: String): String {
        val last = text.substringAfterLast('\n')
        val start = last.trim().trim('*').trim()
        return if (LABELS.any { it.startsWith(start, ignoreCase = true) }) text.dropLast(last.length) else text
    }
}
