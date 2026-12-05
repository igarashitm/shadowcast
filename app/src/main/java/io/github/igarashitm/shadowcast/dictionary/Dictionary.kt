package io.github.igarashitm.shadowcast.dictionary

import java.text.Normalizer
import org.json.JSONArray

/** One sense of a dictionary entry: its definition, a few short examples and tags such as "idiomatic". */
data class Sense(val gloss: String, val examples: List<String> = emptyList(), val tags: List<String> = emptyList())

/**
 * How a word is pronounced (pack schema 2): English IPA ("/ɡɛt/") or a Japanese pitch-accent type
 * ("Heiban"), with tags such as "UK", "General-American" or the regions an accent was recorded for.
 */
data class Pronunciation(val ipa: String? = null, val accent: String? = null, val tags: List<String> = emptyList())

/** A dictionary entry as a pack stores it (#50); [pronunciations] and [common] need pack schema 2. */
data class DictionaryEntry(
    val headword: String,
    val reading: String?,
    val partOfSpeech: String?,
    val senses: List<Sense>,
    val pronunciations: List<Pronunciation> = emptyList(),
    /** JMdict marks the word as common (news1, ichi1, spec1 or gai1). */
    val common: Boolean = false,
    /** Where a merged pack's entry comes from (`entries.source`, en-ja), for its credit; null in single-source packs. */
    val source: String? = null,
)

/**
 * Read access to one installed dictionary pack. The pack is an SQLite file built by
 * `scripts/dictionary/build.py`: entries by a normalized key ([key]), and inflected forms mapped
 * to the keys of their lemmas (Wiktionary's form-of entries: "got" → "get"). On the device it's
 * Android's SQLite, in tests a JDBC driver over the fixture pack.
 */
interface DictionaryPack {
    /** The pack's manifest values: id, languages, source, licence, attribution, entry count. */
    fun meta(): Map<String, String>

    fun entries(key: String): List<DictionaryEntry>

    /** Lemma keys for an inflected form's key, from the pack's form-of data. */
    fun lemmas(key: String): List<String>

    /** Every entry's key, e.g. to complete a half-typed search word (#71). */
    fun headwords(): List<String>

    companion object {
        /**
         * The key an entry is stored and looked up by: NFKC, lower case, typographic apostrophes
         * and dashes made plain, spaces collapsed. "Get the hang of" and "get the hang of " match.
         */
        fun key(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase()
            .replace('’', '\'').replace('‘', '\'').replace('‐', '-').replace('–', '-')
            .trim().replace(Regex("\\s+"), " ")

        /** Pronunciations as the pack stores them: a JSON array of {"ipa"|"accent": ..., "t": [tags]}. */
        fun pronunciations(json: String?): List<Pronunciation> = runCatching {
            val array = JSONArray(json ?: return emptyList())
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                val tags = o.optJSONArray("t")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
                Pronunciation(o.optString("ipa").ifEmpty { null }, o.optString("accent").ifEmpty { null }, tags)
            }.filter { it.ipa != null || it.accent != null }
        }.getOrDefault(emptyList())

        /** Senses as the pack stores them: a JSON array of {"g": gloss, "x": [examples], "t": [tags]}. */
        fun senses(json: String): List<Sense> = runCatching {
            val array = JSONArray(json)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                fun strings(name: String) =
                    o.optJSONArray(name)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
                Sense(o.getString("g"), strings("x"), strings("t"))
            }
        }.getOrDefault(emptyList())
    }
}

/** SQL access a [DictionaryPack] reads through: Android's SQLiteDatabase on a device, JDBC in tests. */
fun interface SqlRows {
    /** The rows of [sql] with [args] bound in order, each as column name → value. */
    fun query(sql: String, args: List<String>): List<Map<String, String?>>
}

/** A [DictionaryPack] over [SqlRows], so the same queries run on the device and in tests. */
class SqlDictionaryPack(private val rows: SqlRows) : DictionaryPack {
    override fun meta(): Map<String, String> = rows.query("SELECT key, value FROM meta", emptyList()).associate {
        requireNotNull(it["key"]) to
            it["value"].orEmpty()
    }

    override fun entries(key: String): List<DictionaryEntry> =
        rows.query("SELECT * FROM entries WHERE key = ? ORDER BY id", listOf(key)).map {
            DictionaryEntry(
                it["headword"].orEmpty(),
                it["reading"]?.ifEmpty { null },
                it["pos"]?.ifEmpty { null },
                DictionaryPack.senses(it["senses"].orEmpty()),
                DictionaryPack.pronunciations(it["pron"]),
                it["common"] == "1",
                it["source"]?.ifEmpty { null },
            )
        }.filter { it.senses.isNotEmpty() }

    override fun lemmas(key: String): List<String> =
        rows.query("SELECT lemma FROM forms WHERE form = ?", listOf(key)).mapNotNull { it["lemma"] }.distinct()

    override fun headwords(): List<String> =
        rows.query("SELECT DISTINCT key FROM entries", emptyList()).mapNotNull { it["key"] }
}
