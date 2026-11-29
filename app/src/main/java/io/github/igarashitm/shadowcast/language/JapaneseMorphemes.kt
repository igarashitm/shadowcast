package io.github.igarashitm.shadowcast.language

import com.atilika.kuromoji.ipadic.Tokenizer

/** A morpheme with its place in the text, part of speech (IPADIC) and reading in hiragana when known. */
data class Morpheme(
    val surface: String,
    val start: Int,
    val pos1: String,
    val pos2: String,
    val pos3: String,
    val reading: String?,
    /** False for a word not in Kuromoji's dictionary, such as a new katakana company name. */
    val known: Boolean = true,
) {
    val end: Int get() = start + surface.length

    val isProperNoun: Boolean get() = pos1 == NOUN && pos2 == PROPER

    companion object {
        const val NOUN = "名詞"
        const val PROPER = "固有名詞"
        const val SUFFIX = "接尾"
        const val PERSON = "人名"
    }
}

/**
 * Kuromoji's morphemes with parts of speech, for matching names by reading (#63). Words in the
 * transcript come from [JapaneseWords]; this gives the finer units and their grammar. A reading
 * Kuromoji doesn't know (an unknown katakana word) is the surface itself when that is all kana.
 */
object JapaneseMorphemes {
    private val tokenizer by lazy { Tokenizer() }

    fun of(text: String): List<Morpheme> = tokenizer.tokenize(text).map { t ->
        val reading = t.reading.takeIf { it != "*" } ?: t.surface.takeIf(JapaneseReading::isKana)
        Morpheme(
            t.surface,
            t.position,
            t.partOfSpeechLevel1,
            t.partOfSpeechLevel2,
            t.partOfSpeechLevel3,
            reading?.let(JapaneseReading::hiragana),
            t.isKnown,
        )
    }
}
