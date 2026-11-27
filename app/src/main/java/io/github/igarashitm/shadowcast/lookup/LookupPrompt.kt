package io.github.igarashitm.shadowcast.lookup

/**
 * Prompt for explaining an expression to a Japanese learner of English.
 *
 * Gemini Nano's Prompt API is only validated for English (and Korean), so the explanation
 * itself is in simple English and Japanese is limited to a short translation line.
 */
object LookupPrompt {
    /** Keeps the prompt well inside the model's ~4,000-token input limit. */
    private const val MAX_CONTEXT_CHARS = 1_200

    fun build(expression: String, context: String): String {
        val trimmedContext = context.trim().let {
            if (it.length <= MAX_CONTEXT_CHARS) it else it.take(MAX_CONTEXT_CHARS) + "…"
        }
        return """
            You are helping a Japanese learner of English understand a podcast.
            Explain the expression "${expression.trim()}" as it is used in this passage:
            "$trimmedContext"

            Answer in exactly this format, briefly:
            Meaning: <plain English explanation in one or two sentences, for this context>
            Japanese: <natural Japanese translation of the expression in this context>
            Nuance: <register or nuance, e.g. casual, idiom, phrasal verb; one sentence>
            Example: <one short new example sentence>
        """.trimIndent()
    }
}
