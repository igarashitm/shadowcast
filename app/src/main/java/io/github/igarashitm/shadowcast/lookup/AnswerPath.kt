package io.github.igarashitm.shadowcast.lookup

/**
 * How an on-device model's explanation reaches a lookup language other than English. Each
 * downloadable model has its own ([io.github.igarashitm.shadowcast.ai.LlmModel.answerPath]),
 * chosen from the #73 benchmark on devices; Gemini Nano's depends on the lookup language, unless
 * the debug setting picks one ([forGemini]).
 */
enum class AnswerPath {
    /** Explains in English; ML Kit translates the answer field by field (Gemini Nano's way, except for Japanese). */
    ENGLISH_ML_KIT,

    /**
     * Explains in English, then the same model translates its own answer, the example staying in
     * the expression's language. The translation is checked like [DIRECT]'s answer. The default for
     * downloadable models.
     */
    ENGLISH_SELF,

    /**
     * Explains in the lookup language itself (#83). The answer's language is checked and, when the
     * model didn't follow, ML Kit translates it ([AnswerLanguage]).
     */
    DIRECT,
    ;

    companion object {
        /** The path from a setting's value (a name), or null for none or one not known. */
        fun fromSetting(value: String): AnswerPath? = entries.firstOrNull { it.name == value }

        /**
         * Gemini Nano's path to an answer in [language]: the debug [setting]'s, or by default
         * [DIRECT] for Japanese and [ENGLISH_ML_KIT] for the others.
         *
         * Decided on 2026-12-31 (#73), after comparing the three on a Pixel with Japanese lookups on
         * an English episode: [ENGLISH_ML_KIT] read worst, and [DIRECT] was sometimes better than
         * [ENGLISH_SELF], as it takes the sentence into account where a translation leans towards
         * word for word. Only Japanese was compared, so the other languages stay as they were.
         */
        fun forGemini(setting: String, language: LookupLanguage): AnswerPath =
            fromSetting(setting) ?: if (language == LookupLanguage.JAPANESE) DIRECT else ENGLISH_ML_KIT

        /** A model's path: the debug [override] when there is one, else the catalogue's [own]. */
        fun effective(own: AnswerPath, override: AnswerPath?): AnswerPath = override ?: own
    }
}
