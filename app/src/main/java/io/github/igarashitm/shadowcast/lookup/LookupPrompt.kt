package io.github.igarashitm.shadowcast.lookup

/**
 * Prompt for explaining an expression to a language learner.
 *
 * Gemini Nano's Prompt API is only validated for English (and Korean), so the explanation is in
 * simple English; other languages are translated on-device afterwards (see [LookupEngine]). The
 * expression can be in any language, which the prompt names; for English expressions the prompt
 * stays the wording that was checked on devices.
 *
 * With [build]'s `senses` from an offline dictionary (#50, #62), the prompt is grounded: the
 * model picks the sense that fits the passage instead of inventing one, which matters most for
 * languages Gemini Nano isn't validated for. This is the one place prompts are built, so a local
 * LLM (#43) asks the same way.
 */
object LookupPrompt {
    /** Keeps the prompt well inside the model's ~4,000-token input limit. */
    private const val MAX_CONTEXT_CHARS = 1_200
    private const val MAX_ABOUT_CHARS = 400
    private const val MAX_SENSES = 5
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
            "\"${clip(context, MAX_CONTEXT_CHARS)}\"",
            senses.takeIf { it.isNotEmpty() }?.let { list ->
                "\nA dictionary lists these senses:\n" +
                    list.take(MAX_SENSES).withIndex().joinToString("\n") { (i, s) ->
                        "${i + 1}. ${clip(s, MAX_SENSE_CHARS)}"
                    } +
                    "\nWhich sense fits this passage? Base the meaning on it."
            },
            "",
            "Answer in exactly this format, briefly:",
            "Meaning: <plain ${if (answerIn == null) "English " else ""}explanation in one or two sentences, for this context>",
            "Nuance: <register or nuance, e.g. casual, idiom, phrasal verb; one sentence>",
            "Example: <one short new example sentence${if (english) "" else " in ${source.englishName}"}>",
            answerIn?.let {
                if (english) {
                    "Write the explanations in $it, keeping the labels and the example sentence in English."
                } else {
                    "Write the explanations in $it, keeping the labels in English and the example sentence in " +
                        "${source.englishName}."
                }
            },
        ).joinToString("\n")
    }

    private fun clip(text: String, max: Int): String = text.trim().replace(Regex("\\s+"), " ").let {
        if (it.length <= max) it else it.take(max) + "…"
    }
}
