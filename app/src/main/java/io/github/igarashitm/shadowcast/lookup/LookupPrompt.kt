package io.github.igarashitm.shadowcast.lookup

/**
 * Prompt for explaining an expression to a learner of English.
 *
 * Gemini Nano's Prompt API is only validated for English (and Korean), so the explanation is in
 * simple English; other languages are translated on-device afterwards (see [LookupEngine]).
 */
object LookupPrompt {
    /** Keeps the prompt well inside the model's ~4,000-token input limit. */
    private const val MAX_CONTEXT_CHARS = 1_200
    private const val MAX_ABOUT_CHARS = 400

    /**
     * [about] describes the episode (its title and the start of its show notes), which helps with
     * names and topic-specific terms.
     */
    fun build(expression: String, context: String, about: String? = null, answerIn: String? = null): String {
        val episode = about?.let { clip(it, MAX_ABOUT_CHARS) }?.ifEmpty { null }
        return listOfNotNull(
            "You are helping a learner of English understand a podcast.",
            episode?.let { "The episode is about: \"$it\"" },
            "Explain the expression \"${expression.trim()}\" as it is used in this passage:",
            "\"${clip(context, MAX_CONTEXT_CHARS)}\"",
            "",
            "Answer in exactly this format, briefly:",
            "Meaning: <plain English explanation in one or two sentences, for this context>",
            "Nuance: <register or nuance, e.g. casual, idiom, phrasal verb; one sentence>",
            "Example: <one short new example sentence>",
            answerIn?.let { "Write the explanations in $it, keeping the labels and the example sentence in English." },
        ).joinToString("\n")
    }

    private fun clip(text: String, max: Int): String = text.trim().replace(Regex("\\s+"), " ").let {
        if (it.length <= max) it else it.take(max) + "…"
    }
}
