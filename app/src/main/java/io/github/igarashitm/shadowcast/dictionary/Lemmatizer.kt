package io.github.igarashitm.shadowcast.dictionary

/**
 * Dictionary forms an English word might come from (#50), most likely first: the word itself,
 * then what simple inflection rules give ("getting" → "get", "tried" → "try", "boxes" → "box",
 * "bigger" → "big", "happier" → "happy"). Wiktionary's form-of data in the pack handles the irregular ones ("got",
 * "went"), so these rules only need the regular patterns. Candidates that aren't words are
 * harmless: they simply aren't in the dictionary.
 */
object Lemmatizer {
    fun english(word: String): List<String> {
        val w = DictionaryPack.key(word).trim {
            !it.isLetterOrDigit() && it != '\''
        }.removeSuffix("'s").removeSuffix("'")
        if (w.isEmpty()) return emptyList()
        val out = linkedSetOf(w)
        fun add(stem: String) {
            if (stem.length >= 2) out += stem
        }
        fun undouble(stem: String) {
            add(stem)
            if (stem.length >= 3 && stem.last() == stem[stem.length - 2] &&
                stem.last() !in "aeiouslz"
            ) {
                add(stem.dropLast(1))
            }
            add(stem + "e")
        }
        when {
            w.endsWith("ies") && w.length > 4 -> add(w.dropLast(3) + "y")
            w.endsWith("ied") && w.length > 4 -> add(w.dropLast(3) + "y")
            w.endsWith("iest") && w.length > 5 -> add(w.dropLast(4) + "y")
            w.endsWith("ier") && w.length > 4 -> add(w.dropLast(3) + "y")
            w.endsWith("ing") && w.length > 4 -> undouble(w.dropLast(3))
            w.endsWith("ed") && w.length > 3 -> undouble(w.dropLast(2))
            w.endsWith("est") && w.length > 4 -> undouble(w.dropLast(3))
            w.endsWith("er") && w.length > 3 -> undouble(w.dropLast(2))
        }
        if (w.endsWith("es") && w.length > 3) add(w.dropLast(2))
        if (w.endsWith("s") && !w.endsWith("ss") && w.length > 2) add(w.dropLast(1))
        return out.toList()
    }
}
