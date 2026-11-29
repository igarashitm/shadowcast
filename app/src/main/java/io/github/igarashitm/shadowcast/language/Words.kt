package io.github.igarashitm.shadowcast.language

/**
 * How text in a language is cut into transcript words and put back together (#61). Internally
 * the transcript pipeline separates words by spaces, so Japanese text is given spaces between its
 * words ([JapaneseWords]) where it enters (recognizer output, publisher cues), and every later
 * step (timing estimation, lead-ins, alignment) works on words as for English. What the user sees
 * joins them without spaces again ([separator]).
 */
object Words {
    /** Languages written without spaces between words, that [JapaneseWords] can segment. */
    fun unspaced(language: String): Boolean = language == Languages.JAPANESE

    /** What goes between words when they are shown or joined into a sentence. */
    fun separator(language: String): String = if (unspaced(language)) "" else " "

    fun split(text: String, language: String): List<String> =
        if (unspaced(language)) JapaneseWords.split(text) else text.split(WHITESPACE).filter { it.isNotBlank() }

    /** [text] with single spaces between its words. */
    fun spaced(text: String, language: String): String = split(text, language).joinToString(" ")

    fun join(words: List<String>, language: String): String = words.joinToString(separator(language))

    private val WHITESPACE = Regex("\\s+")
}

/**
 * Where sentences end, for cutting paragraphs into phrases (#57, #61): a word ending in . ? ! or
 * 。？！ (closing quotes and brackets after it allowed), but not inside a quotation, so 「…。」
 * stays one sentence with what's around it.
 */
object Sentences {
    fun ends(word: String, quoteDepth: Int = 0): Boolean =
        quoteDepth <= 0 && word.trimEnd(*CLOSERS).lastOrNull()?.let { it in ENDS } == true

    /** The quotation depth after [word], from the depth before it: 「『 open, 」』 close. */
    fun depthAfter(depth: Int, word: String): Int =
        (depth + word.count { it in OPEN } - word.count { it in CLOSE }).coerceAtLeast(0)

    private const val ENDS = ".?!。？！"
    private const val OPEN = "「『"
    private const val CLOSE = "」』"
    private val CLOSERS = charArrayOf('"', '”', '\'', ')', '」', '』', '）')
}
