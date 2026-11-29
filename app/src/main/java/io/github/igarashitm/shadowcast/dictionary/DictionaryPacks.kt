package io.github.igarashitm.shadowcast.dictionary

/**
 * A dictionary pack Shadowcast can download (#50): built from Wiktionary or JMdict by the
 * dictpack repository's script and published there as a release asset, gzipped, pinned by
 * [url] and checked against [sha256] and [bytes] before it's unpacked. [url] is null until a
 * release exists; such a pack can still be loaded from a file.
 */
data class DictionaryPackInfo(
    val id: String,
    val name: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    val url: String?,
    val bytes: Long,
    val sha256: String?,
    /** Shown on the credits screen and under every entry, as the licences ask. */
    val attribution: String,
)

object DictionaryPacks {
    const val WIKTIONARY_ATTRIBUTION = "From Wiktionary, by its contributors, CC BY-SA 4.0 and GFDL."

    /**
     * EDRDG's standard acknowledgement for software that uses JMdict, word for word, with the
     * links its licence asks for (edrdg.org/edrdg/licence.html, section 3).
     */
    const val JMDICT_ATTRIBUTION = "This package uses the JMdict/EDICT dictionary files. These files are the " +
        "property of the Electronic Dictionary Research and Development Group, and are used in conformance " +
        "with the Group's licence. https://www.edrdg.org/wiki/index.php/JMdict-EDICT_Dictionary_Project · " +
        "https://www.edrdg.org/edrdg/licence.html"

    val ALL = listOf(
        DictionaryPackInfo("en-en", "English (Wiktionary)", "en", "en", null, 0, null, WIKTIONARY_ATTRIBUTION),
        DictionaryPackInfo("ja-ja", "日本語 (Wiktionary)", "ja", "ja", null, 0, null, WIKTIONARY_ATTRIBUTION),
        DictionaryPackInfo("ja-en", "Japanese → English (JMdict)", "ja", "en", null, 0, null, JMDICT_ATTRIBUTION),
    )

    fun of(id: String): DictionaryPackInfo? = ALL.firstOrNull { it.id == id }
}
