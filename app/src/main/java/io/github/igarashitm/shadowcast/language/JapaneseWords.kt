package io.github.igarashitm.shadowcast.language

import com.atilika.kuromoji.ipadic.Tokenizer
import io.github.igarashitm.shadowcast.asr.TimedToken

/** One morpheme as Kuromoji found it: its text, dictionary form and reading (katakana), when known. */
data class WordForm(
    val surface: String,
    val base: String?,
    val reading: String?,
    /** Kuromoji's first-level part of speech (e.g. 動詞, 助動詞), when known. */
    val pos: String? = null,
)

/** A word of Japanese text: [text] at characters [start] until [end] of the source, made of [forms]. */
data class JapaneseWord(val text: String, val start: Int, val end: Int, val forms: List<WordForm>) {
    /** The dictionary form to look up: the first morpheme's, e.g. 食べる for 食べました. */
    val base: String? get() = forms.firstOrNull()?.base

    /** The reading in katakana, joined over the morphemes, when all are known (for furigana and #62). */
    val reading: String? get() = forms.takeIf { f ->
        f.all { it.reading != null }
    }?.joinToString("") { requireNotNull(it.reading) }
}

/**
 * Japanese text as words for the transcript (#61): highlighting, tap-to-seek and selection work
 * per word, and Japanese has no spaces to find them by. Kuromoji (Apache-2.0, IPADIC dictionary)
 * splits text into morphemes, which are finer than a learner's words (食べ/まし/た), so they are
 * grouped:
 *
 * - auxiliary verbs after verbs and adjectives, verb and noun suffixes, and the conjunctive
 *   particles て/で/ば join the word before them (食べました, 読んで, 学生たち); the copula after a
 *   noun stays a word of its own (学生 / です), as learners read it;
 * - punctuation and closing brackets join the word before them, and opening brackets the word
 *   after, so a line never starts with 、。」 or ends with 「 when the transcript wraps words
 *   (kinsoku), and a sentence end is the end of a word;
 * - whitespace is dropped but always ends a word; Latin words and numbers stay as Kuromoji finds
 *   them.
 *
 * Each word keeps its morphemes' dictionary forms and readings for lookups (#62) and furigana.
 *
 * Never call it on the main thread: the first use loads Kuromoji's dictionary, seconds on a slow
 * phone, and a call there blocks on that load even while [warmUp] runs (an ANR).
 */
object JapaneseWords {
    private val tokenizer by lazy { Tokenizer() }

    /**
     * Loads the dictionary (about 30 MB of tables, a second or two on a phone) ahead of the first
     * use, off the main thread, when a Japanese episode opens.
     */
    fun warmUp() {
        tokenizer.tokenize("準備")
    }

    /**
     * A morpheme as Kuromoji tags it: its [surface], first-level part of speech ([pos], e.g. フィラー,
     * 名詞), dictionary form ([base], when Kuromoji knows it) and offset in the text ([start]).
     */
    data class Morpheme(val surface: String, val pos: String, val base: String? = null, val start: Int = 0)

    /** [text]'s morphemes in order, for rules that need the part of speech (#86's filler cleanup). */
    fun morphemes(text: String): List<Morpheme> = if (text.isBlank()) {
        emptyList()
    } else {
        tokenizer.tokenize(text).map {
            Morpheme(it.surface, it.partOfSpeechLevel1, it.baseForm.takeIf { b -> b != "*" }, it.position)
        }
    }

    fun words(text: String): List<JapaneseWord> {
        if (text.isBlank()) return emptyList()
        val out = mutableListOf<MutableWord>()
        var opening: MutableWord? = null
        for (token in tokenizer.tokenize(text)) {
            val surface = token.surface
            if (surface.isBlank()) continue
            val start = token.position
            val form = WordForm(
                surface,
                token.baseForm.takeIf { it != "*" },
                token.reading.takeIf { it != "*" },
                token.partOfSpeechLevel1,
            )
            val pos1 = token.partOfSpeechLevel1
            val pos2 = token.partOfSpeechLevel2
            val previous = out.lastOrNull()
            when {
                (pos1 == SYMBOL && pos2 == OPENING_BRACKET) || surface in OPENING -> {
                    val word = opening ?: MutableWord(start).also { opening = it }
                    word.add(form, start)
                }

                opening != null -> {
                    val word = requireNotNull(opening)
                    word.add(form, start)
                    out += word
                    opening = null
                }

                previous != null && previous.end == start && joinsPrevious(pos1, pos2, surface, previous) ->
                    previous.add(form, start)

                else -> out += MutableWord(start).also { it.add(form, start) }
            }
            out.lastOrNull()?.lastPos = pos1
        }
        opening?.let { out += it }
        return out.map { JapaneseWord(it.text.toString(), it.start, it.end, it.forms) }
    }

    /** The words of [text], as strings. */
    fun split(text: String): List<String> = words(text).map { it.text }

    /**
     * The words of [text] as character ranges without their punctuation, for selecting words in
     * lookup answers (#39) the same way as in the transcript.
     */
    fun ranges(text: String): List<IntRange> = words(text).mapNotNull { word ->
        var start = word.start
        var end = word.end
        while (start < end && !text[start].isLetterOrDigit()) start++
        while (end > start && !text[end - 1].isLetterOrDigit()) end--
        (start until end).takeIf { start < end }
    }

    /**
     * Recognizer tokens (characters or subword pieces with times, from ReazonSpeech or
     * Parakeet-ja, #60) as Japanese words: each word starts when the token holding its first
     * character starts and ends when the token holding its last one ends.
     */
    fun timed(tokens: List<TimedToken>): List<TimedToken> {
        if (tokens.isEmpty()) return emptyList()
        val text = StringBuilder()
        val owner = mutableListOf<Int>()
        for ((i, token) in tokens.withIndex()) {
            text.append(token.text)
            repeat(token.text.length) { owner += i }
        }
        return words(text.toString()).map { word ->
            val first = tokens[owner[word.start]]
            val last = tokens[owner[(word.end - 1).coerceAtLeast(word.start)]]
            TimedToken(word.text, first.startMs, maxOf(last.endMs, first.startMs))
        }
    }

    private fun joinsPrevious(pos1: String, pos2: String, surface: String, previous: MutableWord): Boolean = when {
        pos1 == SYMBOL -> true
        surface in CLOSING || surface in SENTENCE_ENDS -> true
        pos1 == AUXILIARY_VERB -> previous.lastPos in INFLECTING
        pos1 == VERB && (pos2 == SUFFIX || pos2 == DEPENDENT) -> previous.lastPos in INFLECTING
        pos1 == NOUN && pos2 == SUFFIX -> previous.lastPos == NOUN
        pos1 == PARTICLE && pos2 == CONJUNCTIVE_PARTICLE && surface in CONJUNCTIVE -> previous.lastPos in INFLECTING
        else -> false
    }

    private class MutableWord(val start: Int) {
        val text = StringBuilder()
        val forms = mutableListOf<WordForm>()
        var end = start
        var lastPos: String? = null

        fun add(form: WordForm, at: Int) {
            text.append(form.surface)
            forms += form
            end = at + form.surface.length
        }
    }

    private const val SYMBOL = "記号"
    private const val OPENING_BRACKET = "括弧開"
    private const val AUXILIARY_VERB = "助動詞"
    private const val VERB = "動詞"
    private const val NOUN = "名詞"
    private const val PARTICLE = "助詞"
    private const val SUFFIX = "接尾"
    private const val DEPENDENT = "非自立"
    private const val CONJUNCTIVE_PARTICLE = "接続助詞"
    private val INFLECTING = setOf(VERB, "形容詞", AUXILIARY_VERB)
    private val CONJUNCTIVE = setOf("て", "で", "ば")
    private val OPENING = setOf("「", "『", "（", "(", "［", "[", "【", "〈", "《", "“")
    private val CLOSING = setOf("」", "』", "）", ")", "］", "]", "】", "〉", "》", "”")
    private val SENTENCE_ENDS = setOf("。", "、", "？", "！", "?", "!", "…", "・", "，", "．")
}
