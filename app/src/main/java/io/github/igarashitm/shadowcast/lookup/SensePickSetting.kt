package io.github.igarashitm.shadowcast.lookup

/**
 * Whether a model picks a dictionary sense in context ([SensePick], #85) or explains the word below
 * the dictionary entry: the debug setting, whose [DEFAULT] depends on the model that answers.
 */
enum class SensePickSetting {
    /**
     * Gemini Nano explains, downloadable models pick.
     *
     * Decided for Gemini Nano on 2026-12-31 (#73), after comparing both on a Pixel with Japanese
     * lookups on an English episode: the whole entry is shown above already, so a picked sense adds
     * little and the other senses help too, while an explanation reinforces the entry. The
     * downloadable models haven't been compared yet, so they keep the pick.
     */
    DEFAULT,
    ON,
    OFF,
    ;

    /** Whether the answering model picks: Gemini Nano ([gemini]) or a downloadable one. */
    fun picks(gemini: Boolean): Boolean = when (this) {
        DEFAULT -> !gemini
        ON -> true
        OFF -> false
    }

    companion object {
        /** The setting stored as [value] (a name): [DEFAULT] for an empty or unknown one. */
        fun of(value: String): SensePickSetting = entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}
