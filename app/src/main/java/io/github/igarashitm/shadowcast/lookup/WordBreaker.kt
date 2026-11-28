package io.github.igarashitm.shadowcast.lookup

/**
 * Finds the words in a text, as character ranges, skipping spaces and punctuation. Languages such
 * as Japanese and Chinese are written without spaces, so this needs a dictionary-based word
 * iterator ([IcuWordBreaker] on the device) rather than splitting at whitespace.
 */
fun interface WordBreaker {
    /** The words of [text], written in the language with BCP-47 code [language], in order. */
    fun words(text: String, language: String): List<IntRange>
}
