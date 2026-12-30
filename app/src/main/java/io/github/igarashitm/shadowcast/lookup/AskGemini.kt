package io.github.igarashitm.shadowcast.lookup

import java.util.Locale

/**
 * How the Debug-only "Ask Gemini (test)" button opens the Gemini app (#89, step 1). The test finds
 * out which style lets one Back or one swipe return to the lookup card; step 2 keeps the one that
 * passes on devices and removes the others.
 */
enum class GeminiStyle(val label: String) {
    /** `ACTION_SEND` started from the activity, with no extra flags. */
    PLAIN("Plain"),

    /** `ACTION_SEND` in its own task and window, above Shadowcast. */
    SEPARATE_WINDOW("Separate window"),

    /** `ACTION_SEND` next to Shadowcast in split screen, where the device allows it. */
    SIDE_BY_SIDE("Side by side"),

    /** `ACTION_PROCESS_TEXT`, offered only if the Gemini app handles it. */
    PROCESS_TEXT("Process text"),
    ;

    companion object {
        /** The style stored in the setting, or [PLAIN] for an empty or unknown one. */
        fun fromSetting(name: String): GeminiStyle = entries.firstOrNull { it.name == name } ?: PLAIN
    }
}

/** Which question the Debug-only "Ask Gemini (test)" button asks (#89), for comparing the answers in real use. */
enum class QuestionStyle(val label: String) {
    /** What the expression means here, and nothing else. */
    PLAIN("Plain"),

    /** A short answer for a learner: the meaning here, the nuance and an example or two. */
    LEARNER("Learner"),
    ;

    companion object {
        /** The style stored in the setting, or [PLAIN] for an empty or unknown one. */
        fun fromSetting(name: String): QuestionStyle = entries.firstOrNull { it.name == name } ?: PLAIN
    }
}

/**
 * The text "Ask Gemini" hands to the Gemini app (#89): a short question in the lookup language
 * about the expression, then the same passage the lookup prompt explains it in. English and
 * Japanese have their own wording; other lookup languages ask in English and name the language to
 * answer in, which Gemini follows. A [QuestionStyle.LEARNER] question names the expression's language
 * as the one being learned and asks for examples in it, translated when the answer is in another one.
 * Nothing here is logged: it's podcast text.
 */
object GeminiQuestion {
    /** The longest passage sent, kept around the expression so a long selection context stays on topic. */
    const val MAX_CONTEXT = 600

    /** The longest expression sent: a selection can run over many words. */
    const val MAX_EXPRESSION = 200

    fun of(request: LookupRequest, style: QuestionStyle = QuestionStyle.PLAIN): String {
        val expression = clip(request.expression, MAX_EXPRESSION)
        val passage = passage(request.context, expression)
        val question = when (style) {
            QuestionStyle.PLAIN -> plain(expression, request.answer)
            QuestionStyle.LEARNER -> learner(expression, request.source, request.answer)
        }
        return if (passage.isEmpty()) question else "$question\n\n\"$passage\""
    }

    private fun plain(expression: String, answer: LookupLanguage): String = when (answer.code) {
        LookupLanguage.ENGLISH.code -> "What does \"$expression\" mean in this context?"
        LookupLanguage.JAPANESE.code -> "この文脈で「$expression」はどういう意味ですか？"
        else -> "What does \"$expression\" mean in this context? Please answer in ${answer.englishName}."
    }

    private fun learner(expression: String, source: LookupLanguage, answer: LookupLanguage): String {
        val translated = source.code != answer.code
        if (answer.code == LookupLanguage.JAPANESE.code) {
            val language = Locale.forLanguageTag(source.code).getDisplayLanguage(Locale.JAPANESE)
            return listOf(
                "「$expression」について、${language}学習者向けに短く説明してください。",
                "・この文脈での意味",
                "・ニュアンスや使う場面（くだけた表現か、改まった表現かなど）",
                if (translated) "・${language}の例文を1〜2つ（それぞれ日本語訳つき）" else "・例文を1〜2つ",
            ).joinToString("\n")
        }
        return listOfNotNull(
            "Explain \"$expression\" to a learner of ${source.englishName}. Keep the answer short:",
            "- what it means in this context",
            "- its nuance or register, e.g. casual, formal or idiomatic",
            "- one or two example sentences" +
                if (translated) " in ${source.englishName}, each translated into ${answer.englishName}" else "",
            "Please answer in ${answer.englishName}.".takeIf { answer.code != LookupLanguage.ENGLISH.code },
        ).joinToString("\n")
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
 * The language of the second "Ask Gemini" button (#89): another one the user reads, in which the
 * same question may get a more useful answer than in the lookup language.
 */
object SecondLanguage {
    /**
     * The first of the [preferred] languages (the device's BCP-47 tags, in order) that is neither the
     * [lookup] language nor the [episode]'s, or null when there is none. Regions and scripts don't
     * count, so British English is no other language than English.
     */
    fun of(preferred: List<String>, lookup: String, episode: String): LookupLanguage? {
        val taken = setOf(base(lookup), base(episode))
        return preferred.map(::base).firstOrNull { it.isNotEmpty() && it !in taken }?.let(::language)
    }

    /** The button's text: in Japanese for Japanese, else in English like the rest of the test. */
    fun label(language: LookupLanguage): String =
        if (language == LookupLanguage.JAPANESE) "日本語で聞く" else "Ask Gemini in ${language.englishName}"

    private fun base(tag: String): String = Locale.forLanguageTag(tag).language

    /** Any language can be asked in, also one lookups can't be shown in. */
    private fun language(code: String): LookupLanguage = LookupLanguage.ALL.firstOrNull { it.code == code }
        ?: Locale.forLanguageTag(code).let {
            LookupLanguage(code, it.getDisplayLanguage(it), it.getDisplayLanguage(Locale.ENGLISH))
        }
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
