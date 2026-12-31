package io.github.igarashitm.shadowcast.lookup

/**
 * Prompt for explaining an expression to a language learner.
 *
 * Gemini Nano's Prompt API is only validated for English (and Korean), so the explanation is in
 * simple English, translated on-device afterwards (see [LookupEngine]), unless the [AnswerPath] asks
 * for it in the lookup language, as Gemini Nano's does for Japanese. The
 * expression can be in any language, which the prompt names; for English expressions the prompt
 * stays the wording that was checked on devices.
 *
 * With [build]'s `senses` from an offline dictionary (#50, #62), the prompt is grounded: the
 * model picks the sense that fits the passage instead of inventing one, which matters most for
 * languages Gemini Nano isn't validated for. When the dictionary only has a word of the expression
 * (`sensesOf`), its senses are offered as help with that word: asked which one fits, a small model
 * gave one as the meaning of the whole phrase (#73). This is the one place prompts are built, so a local
 * LLM (#43) asks the same way.
 */
object LookupPrompt {
    /** Keeps the prompt well inside the model's ~4,000-token input limit. */
    private const val MAX_ABOUT_CHARS = 400

    /** At most this many dictionary senses ground an explanation. */
    const val MAX_SENSES = 5
    private const val MAX_SENSE_CHARS = 200

    /**
     * [about] describes the episode (its title and the start of its show notes), which helps with
     * names and topic-specific terms.
     */
    fun build(
        expression: String,
        context: String,
        about: String? = null,
        answerIn: String? = null,
        source: LookupLanguage = LookupLanguage.ENGLISH,
        senses: List<String> = emptyList(),
        sensesOf: String? = null,
        withExample: Boolean = true,
        meaningLength: String = MEANING_LENGTH,
    ): String {
        val episode = about?.let { clip(it, MAX_ABOUT_CHARS) }?.ifEmpty { null }
        val english = source == LookupLanguage.ENGLISH
        return listOfNotNull(
            if (english) {
                "You are helping a learner of English understand a podcast."
            } else {
                "You are helping a language learner understand a podcast."
            },
            episode?.let { "The episode is about: \"$it\"" },
            "Explain the ${if (english) "" else "${source.englishName} "}expression \"${expression.trim()}\" " +
                "as it is used in this passage:",
            "\"${clip(context, MAX_CONTEXT)}\"",
            senses.takeIf { it.isNotEmpty() }?.let { list ->
                val intro = if (sensesOf == null) {
                    "A dictionary lists these senses:"
                } else {
                    "A dictionary has no entry for the whole expression, only for its part \"${sensesOf.trim()}\":"
                }
                val use = if (sensesOf == null) {
                    "Which sense fits this passage? Base the meaning on it."
                } else {
                    "Use these senses only as help with that part. Explain what the whole expression " +
                        "\"${expression.trim()}\" means in this passage."
                }
                "\n$intro\n" +
                    list.take(MAX_SENSES).withIndex().joinToString("\n") { (i, s) ->
                        "${i + 1}. ${clip(s, MAX_SENSE_CHARS)}"
                    } +
                    "\n$use"
            },
            "",
            "Answer in exactly this format, briefly:",
            "Meaning: <what the expression means in this passage, in $meaningLength plain " +
                "${if (answerIn == null) "English " else ""}sentences>",
            if (withExample) {
                "Example: <one new sentence${if (english) "" else " in ${source.englishName}"} that uses the " +
                    "expression, with no explanation>"
            } else {
                null
            },
            answerIn?.let {
                when {
                    !withExample -> "Write the explanations in $it, keeping the labels in English."

                    english -> "Write the explanations in $it, keeping the labels and the example sentence in English."

                    else ->
                        "Write the explanations in $it, keeping the labels in English and the example sentence in " +
                            "${source.englishName}."
                }
            },
        ).joinToString("\n")
    }

    /**
     * The fields of an English answer in [build]'s format, one per line, for the model to translate
     * ([translation]): anything else it wrote is left out. Null when it wrote no meaning.
     */
    fun answerFields(answer: String): String? = LookupAnswer.parse(answer)
        .filter { it.label == MEANING || it.label == EXAMPLE }
        .takeIf { fields -> fields.any { it.label == MEANING } }
        ?.joinToString("\n") { "${it.label}: ${it.value}" }

    /**
     * Asks the model to translate its own English answer ([fields], from [answerFields]) about
     * [expression] into [language] ([AnswerPath.ENGLISH_SELF]): the meaning translated, the
     * example kept as written, the labels in English so the answer reads like any other.
     */
    fun translation(
        expression: String,
        fields: String,
        language: LookupLanguage,
        source: LookupLanguage = LookupLanguage.ENGLISH,
    ): String {
        val example = fields.lines().any { it.startsWith("$EXAMPLE:") }
        return listOfNotNull(
            "Translate this explanation of the ${source.englishName} expression \"${expression.trim()}\" into " +
                "${language.englishName}, for a language learner:",
            "",
            fields,
            "",
            "Translate the Meaning into natural ${language.englishName}." +
                if (example) " Copy the Example unchanged, in ${source.englishName}." else "",
            "Answer in exactly this format, keeping the labels in English:",
            "Meaning: <the meaning in ${language.englishName}>",
            if (example) "Example: <the example, unchanged>" else null,
        ).joinToString("\n")
    }

    /** How long the Meaning is asked to be; the #73 benchmark compares longer ones. */
    const val MEANING_LENGTH = "one or two"

    /** The most the passage can be, to keep the prompt well inside the model's input. */
    const val MAX_CONTEXT = 1_200

    private const val MEANING = "Meaning"
    private const val EXAMPLE = "Example"

    private fun clip(text: String, max: Int): String = text.trim().replace(Regex("\\s+"), " ").let {
        if (it.length <= max) it else it.take(max) + "…"
    }
}
