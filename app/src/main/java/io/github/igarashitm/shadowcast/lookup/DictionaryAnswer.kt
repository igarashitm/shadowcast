package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.dictionary.DictionaryEntry
import io.github.igarashitm.shadowcast.dictionary.DictionaryHit
import io.github.igarashitm.shadowcast.dictionary.DictionaryPacks
import io.github.igarashitm.shadowcast.dictionary.Pronunciation
import io.github.igarashitm.shadowcast.language.JapaneseReading

/** Where lookups find dictionary entries (#50): the installed packs on a device, a fake in tests. */
fun interface DictionarySource {
    /** The entry for [request] from the pack its languages route to, or null when none has it. */
    suspend fun find(request: LookupRequest): DictionaryResult?

    /** Dictionary forms of [word] in [language] from the packs' form tables ("got" → "get"); none by default. */
    suspend fun lemmas(word: String, language: String): List<String> = emptyList()
}

/**
 * A dictionary entry found for a lookup: its definitions are in [glosses]; [attribution] names the
 * source, and [pack] is the pack's name for the card's header.
 */
data class DictionaryResult(
    val hit: DictionaryHit,
    val glosses: LookupLanguage,
    val attribution: String,
    val pack: String = "",
)

/** A dictionary entry as lines of a lookup card. */
object DictionaryAnswer {
    /**
     * The pronunciations for one line: IPA with their accents ("/ɡɛt/ UK, US · /ɡɪt/"), or the
     * pitch-accent types with the regions they were recorded for, so a Kyoto or Osaka accent isn't
     * taken for the standard Tokyo one. The sheet joins them into words ([AnswerNote.Pronunciations]).
     */
    fun pronunciation(
        pronunciations: List<Pronunciation>,
        pitchAccent: Boolean = SHOW_PITCH_ACCENT,
    ): List<PronunciationItem>? {
        val shown = pronunciations.filter { it.ipa != null || pitchAccent }
        if (shown.isEmpty()) return null
        return shown.map { p ->
            PronunciationItem(
                p.ipa,
                p.accent?.lowercase().takeIf { p.ipa == null },
                p.tags.map { ACCENT_NAMES[it] ?: it }.distinct(),
            )
        }
    }

    /**
     * Whether Japanese pitch-accent types are shown. Off: the current Japanese Wiktionary extract
     * records them mostly for Kyoto and Osaka, which a learner of standard (Tokyo) Japanese could
     * take as the norm. The packs keep them, so they can be shown once the owner decides.
     */
    const val SHOW_PITCH_ACCENT = false

    private val ACCENT_NAMES = mapOf("Received-Pronunciation" to "UK", "General-American" to "US")

    /**
     * The entries a card shows of [hit]: its first [MAX_ENTRIES]. When they only name the form
     * ("brought"), the base word's follow, [MAX_ENTRIES] of a single one or one each of several
     * ("leaves": leave, leaf).
     */
    fun shown(hit: DictionaryHit): List<DictionaryEntry> {
        val own = hit.entries.take(MAX_ENTRIES)
        if (!hit.formOnly) return own
        return own + hit.bases.flatMap { it.entries.take(if (hit.bases.size == 1) MAX_ENTRIES else 1) }
    }

    /** The credit for what a card shows of [hit] ([shown]), or the pack's [attribution]. */
    fun attribution(hit: DictionaryHit, attribution: String): String = attribution(shown(hit), attribution)

    /** The credit for [entries]: their sources in a merged pack (en-ja), each once, else the pack's [attribution]. */
    fun attribution(entries: List<DictionaryEntry>, attribution: String): String {
        val sources = entries.mapNotNull { it.source?.let(DictionaryPacks::attributionOf) }
        return sources.distinct().joinToString(" ").ifEmpty { attribution }
    }

    /**
     * The sense label at the start of a gloss: en-ja's translations carry the English sense they
     * translate in 〔〕 ("〔simple or easy job〕お茶の子"), which the card shows smaller. Null when
     * there is none.
     */
    fun senseLabel(gloss: String): IntRange? {
        if (!gloss.startsWith('〔')) return null
        val end = gloss.indexOf('〕')
        return if (end > 0) 0..end else null
    }

    /**
     * Sense [sense] of entry [entry] of [result] ([DictionaryHit.allEntries]) as the card's "in
     * this context" lines (#85): the headword, the gloss as the dictionary has it, numbered as the
     * dictionary card numbers it, and its examples, laid out like [lines].
     */
    fun chosen(result: DictionaryResult, entry: Int, sense: Int, source: LookupLanguage): List<AnswerLine> {
        val e = result.hit.allEntries[entry]
        val s = e.senses[sense]
        val reading = e.reading?.let(JapaneseReading::hiragana)?.takeIf { it != e.headword }
        val tags = s.tags.takeIf { it.isNotEmpty() }?.joinToString(", ", "(", ") ").orEmpty()
        return listOf(
            AnswerLine(
                null,
                JapaneseReading.withReading(e.headword, reading) + (e.partOfSpeech?.let { " · $it" } ?: ""),
                source,
                common = e.common,
            ),
            AnswerLine("${sense + 1}", tags + s.gloss, result.glosses),
        ) + s.examples.map { AnswerLine(null, "“$it”", source) }
    }

    /** Senses shown per entry, and entries per lookup; the rest are rarely what a learner needs. */
    const val MAX_SENSES = 5
    const val MAX_ENTRIES = 2

    /**
     * The headword (with reading and part of speech), numbered definitions passed through
     * [gloss] (a translation, when the pack's language isn't the lookup language), examples in
     * the expression's language [source]. The pack's attribution goes under them as the card's
     * footer ([AnswerSection.Dictionary]), as its licence asks.
     */
    suspend fun lines(
        result: DictionaryResult,
        source: LookupLanguage,
        gloss: suspend (String) -> String,
    ): List<AnswerLine> {
        val out = mutableListOf<AnswerLine>()
        for (entry in shown(result.hit)) {
            val reading = entry.reading?.let(JapaneseReading::hiragana)?.takeIf { it != entry.headword }
            val head = JapaneseReading.withReading(entry.headword, reading)
            out += AnswerLine(
                null,
                head + (entry.partOfSpeech?.let { " · $it" } ?: ""),
                source,
                common = entry.common,
            )
            pronunciation(entry.pronunciations)?.let { out += AnswerLine.note(AnswerNote.Pronunciations(it)) }
            for ((i, sense) in entry.senses.take(MAX_SENSES).withIndex()) {
                val tags = sense.tags.takeIf { it.isNotEmpty() }?.joinToString(", ", "(", ") ").orEmpty()
                out += AnswerLine("${i + 1}", tags + gloss(sense.gloss), result.glosses)
                for (example in sense.examples) out += AnswerLine(null, "“$example”", source)
            }
        }
        return out
    }
}
