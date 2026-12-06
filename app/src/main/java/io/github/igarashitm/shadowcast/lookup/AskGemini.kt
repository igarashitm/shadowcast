package io.github.igarashitm.shadowcast.lookup

/**
 * How the Debug-only "Ask Gemini (test)" button opens the Gemini app (#89, step 1). The test finds
 * out which style lets one Back or one swipe return to the lookup card; step 2 keeps the one that
 * passes on devices and removes the others.
 */
enum class GeminiStyle(val label: String, val copies: Boolean = false) {
    /** `ACTION_SEND` started from the activity, with no extra flags. */
    PLAIN("Plain"),

    /** `ACTION_SEND` in its own task and window, above Shadowcast. */
    SEPARATE_WINDOW("Separate window"),

    /** `ACTION_SEND` next to Shadowcast in split screen, where the device allows it. */
    SIDE_BY_SIDE("Side by side"),

    /** `ACTION_PROCESS_TEXT`, offered only if the Gemini app handles it. */
    PROCESS_TEXT("Process text"),

    /**
     * The question copied, then the default assistant (`ACTION_ASSIST`): to see whether Gemini's
     * floating overlay opens over Shadowcast, where the user pastes or asks about the screen.
     */
    ASSISTANT_OVERLAY("Assistant overlay", copies = true),

    /** The question copied, then the Gemini app's main screen, where the user can start a temporary chat and paste. */
    COPY_AND_OPEN("Copy, then open Gemini", copies = true),
    ;

    companion object {
        /** The style stored in the setting, or [PLAIN] for an empty or unknown one. */
        fun fromSetting(name: String): GeminiStyle = entries.firstOrNull { it.name == name } ?: PLAIN
    }
}

/**
 * The text "Ask Gemini" hands to the Gemini app (#89): a short question in the lookup language
 * about the expression, then the same passage the lookup prompt explains it in. English and
 * Japanese have their own wording; other lookup languages ask in English and name the language to
 * answer in, which Gemini follows. Nothing here is logged: it's podcast text.
 */
object GeminiQuestion {
    /** The longest passage sent, kept around the expression so a long selection context stays on topic. */
    const val MAX_CONTEXT = 600

    /** The longest expression sent: a selection can run over many words. */
    const val MAX_EXPRESSION = 200

    fun of(request: LookupRequest): String {
        val expression = clip(request.expression, MAX_EXPRESSION)
        val passage = passage(request.context, expression)
        val question = when (request.answer.code) {
            LookupLanguage.ENGLISH.code -> "What does \"$expression\" mean in this context?"
            LookupLanguage.JAPANESE.code -> "この文脈で「$expression」はどういう意味ですか？"
            else -> "What does \"$expression\" mean in this context? Please answer in ${request.answer.englishName}."
        }
        return if (passage.isEmpty()) question else "$question\n\n\"$passage\""
    }

    /**
     * [context] with its whitespace collapsed, trimmed to [MAX_CONTEXT] characters around the first
     * occurrence of [expression] (or from the start when it isn't there), with "…" where it was cut.
     */
    fun passage(context: String, expression: String): String {
        val text = normalized(context)
        if (text.length <= MAX_CONTEXT) return text
        val at = text.indexOf(expression, ignoreCase = true)
        val start = if (at < 0) {
            0
        } else {
            (at + expression.length / 2 - MAX_CONTEXT / 2).coerceIn(0, text.length - MAX_CONTEXT)
        }
        val end = start + MAX_CONTEXT
        return (if (start > 0) "…" else "") + text.substring(start, end).trim() + if (end < text.length) "…" else ""
    }

    private fun normalized(text: String) = text.trim().replace(Regex("\\s+"), " ")

    private fun clip(text: String, max: Int) = normalized(text).let { if (it.length <= max) it else it.take(max) + "…" }
}

/**
 * When Shadowcast handed a lookup to Gemini, to log the time away once it's back in front (#89).
 * Only the latest hand-off counts, and each one is reported once.
 */
class AwayClock(private val now: () -> Long) {
    private var left: Pair<GeminiStyle, Long>? = null

    fun left(style: GeminiStyle) {
        left = style to now()
    }

    /** The style and milliseconds away of the hand-off not yet reported, or null if there is none. */
    fun back(): Pair<GeminiStyle, Long>? = left?.let { (style, at) ->
        left = null
        style to now() - at
    }
}
