package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.dictionary.DictionaryHit
import io.github.igarashitm.shadowcast.dictionary.Pronunciation
import io.github.igarashitm.shadowcast.language.JapaneseReading

/** Where lookups find dictionary entries (#50): the installed packs on a device, a fake in tests. */
fun interface DictionarySource {
    /** The entry for [request] from the pack its languages route to, or null when none has it. */
    suspend fun find(request: LookupRequest): DictionaryResult?
}

/** A dictionary entry found for a lookup: its definitions are in [glosses]; [attribution] names the source. */
data class DictionaryResult(val hit: DictionaryHit, val glosses: LookupLanguage, val attribution: String)

/** A dictionary entry as lines of a lookup card. */
object DictionaryAnswer {
    /**
     * The pronunciations in one line: IPA with their accents ("/ɡɛt/ UK, US · /ɡɪt/"), or the
     * pitch-accent types with the regions they were recorded for, so a Kyoto or Osaka accent isn't
     * taken for the standard Tokyo one.
     */
    fun pronunciation(pronunciations: List<Pronunciation>, pitchAccent: Boolean = SHOW_PITCH_ACCENT): String? {
        val shown = pronunciations.filter { it.ipa != null || pitchAccent }
        if (shown.isEmpty()) return null
        return shown.joinToString(" · ") { p ->
            val tags = p.tags.map { ACCENT_NAMES[it] ?: it }.distinct().joinToString(", ")
            val what = p.ipa ?: "pitch accent: ${p.accent?.lowercase()}"
            if (tags.isEmpty()) what else "$what ($tags)"
        }
    }

    /**
     * Whether Japanese pitch-accent types are shown. Off: the current Japanese Wiktionary extract
     * records them mostly for Kyoto and Osaka, which a learner of standard (Tokyo) Japanese could
     * take as the norm. The packs keep them, so they can be shown once the owner decides.
     */
    const val SHOW_PITCH_ACCENT = false

    private val ACCENT_NAMES = mapOf("Received-Pronunciation" to "UK", "General-American" to "US")

    /** Senses shown per entry, and entries per lookup; the rest are rarely what a learner needs. */
    const val MAX_SENSES = 5
    const val MAX_ENTRIES = 2

    /**
     * The headword (with reading and part of speech), numbered definitions passed through
     * [gloss] (a translation, when the pack's language isn't the lookup language), examples in
     * the expression's language [source], and the pack's attribution, as its licence asks.
     */
    suspend fun lines(
        result: DictionaryResult,
        source: LookupLanguage,
        gloss: suspend (String) -> String,
    ): List<AnswerLine> {
        val out = mutableListOf<AnswerLine>()
        for (entry in result.hit.entries.take(MAX_ENTRIES)) {
            val reading = entry.reading?.let(JapaneseReading::hiragana)?.takeIf { it != entry.headword }
            val head = JapaneseReading.withReading(entry.headword, reading)
            out += AnswerLine(
                null,
                head + (entry.partOfSpeech?.let { " · $it" } ?: "") + if (entry.common) " · common" else "",
                source,
            )
            pronunciation(entry.pronunciations)?.let { out += AnswerLine(null, it, null) }
            for ((i, sense) in entry.senses.take(MAX_SENSES).withIndex()) {
                val tags = sense.tags.takeIf { it.isNotEmpty() }?.joinToString(", ", "(", ") ").orEmpty()
                out += AnswerLine("${i + 1}", tags + gloss(sense.gloss), result.glosses)
                for (example in sense.examples) out += AnswerLine(null, "“$example”", source)
            }
        }
        out += AnswerLine(null, result.attribution, null)
        return out
    }
}
