package io.github.igarashitm.shadowcast.dictionary

import java.text.Normalizer
import org.json.JSONArray

/** One sense of a dictionary entry: its definition, a few short examples and tags such as "idiomatic". */
data class Sense(val gloss: String, val examples: List<String> = emptyList(), val tags: List<String> = emptyList())

/** A dictionary entry as a pack stores it (#50). */
data class DictionaryEntry(
    val headword: String,
    val reading: String?,
    val partOfSpeech: String?,
    val senses: List<Sense>,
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

    companion object {
        /**
         * The key an entry is stored and looked up by: NFKC, lower case, typographic apostrophes
         * and dashes made plain, spaces collapsed. "Get the hang of" and "get the hang of " match.
         */
        fun key(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase()
            .replace('’', '\'').replace('‘', '\'').replace('‐', '-').replace('–', '-')
            .trim().replace(Regex("\\s+"), " ")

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
        rows.query("SELECT headword, reading, pos, senses FROM entries WHERE key = ? ORDER BY id", listOf(key)).map {
            DictionaryEntry(
                it["headword"].orEmpty(),
                it["reading"]?.ifEmpty { null },
                it["pos"]?.ifEmpty { null },
                DictionaryPack.senses(it["senses"].orEmpty()),
            )
        }.filter { it.senses.isNotEmpty() }

    override fun lemmas(key: String): List<String> =
        rows.query("SELECT lemma FROM forms WHERE form = ?", listOf(key)).mapNotNull { it["lemma"] }.distinct()
}
