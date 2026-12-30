package io.github.igarashitm.shadowcast.dictionary

/** The word another one is a form of ("see" for "saw"), as its dictionary writes it, with its [entries]. */
data class BaseWord(val word: String, val entries: List<DictionaryEntry>)

/**
 * Finds the base words of an inflected English word that has an entry of its own. en-ja gives
 * "brought" an entry that only says "bringの過去・過去分詞形。", which doesn't help a learner who doesn't
 * know "bring", and "saw" one for the tool, with "see" named in a later entry or nowhere on the card.
 *
 * A base word has to be in the pack's forms table and named as one by a gloss ("seeの過去形。",
 * "（badの比較級）より悪い。"). The table alone isn't enough: it also relates "better" to "bettor" and
 * "data" to "datum". The table is followed one step only. English Wiktionary's own pack leaves
 * form-of entries out, so there no gloss names a base word and nothing changes.
 */
object BaseWords {
    private const val NAME = "[A-Za-zÀ-ɏ][A-Za-zÀ-ɏ0-9'’. -]*"
    private const val ASIDE = "[（(][^）)]*[）)]"
    private const val QUOTE = "[\"“”']?"

    /** Words that say which form it is; abbreviations (短縮) aren't inflections. */
    private const val FORM = "過去|分詞|複数|単数|比較級|最上級|人称|現在|動名詞|三単現"

    /** A name, or several ("sheathe, sheath"), up to the の that makes it "form of". */
    private const val NAMED = "$QUOTE$NAME$QUOTE\\s*(?:$ASIDE\\s*)?の"

    /** The whole gloss is asides, a name and words for its form: nothing is left that is a meaning. */
    private val FORM_ONLY = Regex(
        "^\\s*(?:$ASIDE\\s*)*(?:$NAME[,/、]\\s*)*$NAMED" +
            "(?:$FORM|直説法|仮定法|接続法|進行|単純|動詞|または|又は|及び|および|もしくは|形|型|第|三|3|と|の|・|、|，|,|/|\\s|$ASIDE)++[。.]?\\s*$",
    )

    /** Whether [gloss] only says which word's form this is ("bringの過去・過去分詞形。"), without a meaning. */
    fun isFormOnly(gloss: String): Boolean = FORM_ONLY.matches(gloss)

    /** Whether [gloss] says the word is a form of [lemma] (a key), alone or before a meaning. */
    private fun names(gloss: String, lemma: String): Boolean = Regex(
        "(?<![A-Za-zÀ-ɏ'’-])${Regex.escape(
            lemma,
        )}$QUOTE\\s*(?:$ASIDE\\s*)?(?:[,/、]\\s*$NAME$QUOTE\\s*)?の[^。）)]*?(?:$FORM)",
    ).containsMatchIn(DictionaryPack.key(gloss).replace('(', '（').replace(')', '）'))

    /**
     * The base words of [key], whose own [entries] name them, in the forms table's order. Their
     * entries of the part of speech that names them come first, so "leaves", the verb, leads to
     * "leave", the verb; entries that are themselves only forms are left out. An entry written
     * differently ("Is", several of the letter I) doesn't name base words for the word itself.
     */
    fun of(pack: DictionaryPack, key: String, entries: List<DictionaryEntry>): List<BaseWord> {
        val same = entries.filter { it.headword == key }.ifEmpty { entries }
        return pack.lemmas(key).filter { it != key }.mapNotNull { lemma ->
            val naming = same.filter { entry -> entry.senses.any { names(it.gloss, lemma) } }
            if (naming.isEmpty()) return@mapNotNull null
            val parts = naming.map { it.partOfSpeech }.toSet()
            val found = pack.entries(lemma).filterNot { entry -> entry.senses.all { isFormOnly(it.gloss) } }
                .sortedBy { it.partOfSpeech !in parts }
            if (found.isEmpty()) return@mapNotNull null
            BaseWord((found.firstOrNull { it.headword == lemma } ?: found.first()).headword, found)
        }
    }
}
