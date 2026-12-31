package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.dictionary.DictionaryEntry
import io.github.igarashitm.shadowcast.dictionary.DictionaryHit
import io.github.igarashitm.shadowcast.dictionary.Sense
import io.github.igarashitm.shadowcast.language.WordForm
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DictionaryChipsTest {
    /** A dictionary with [entries]; like the real lookup, a selection without its own entry falls back to its first word. */
    private fun dictionary(vararg entries: String): suspend (String, List<WordForm>) -> DictionaryHit? =
        { text, forms ->
            val key = text.lowercase()
            val first = (forms.firstOrNull()?.base ?: key.split(" ").first())
            val matched = when {
                key in entries -> key

                forms.isNotEmpty() && forms.joinToString("") { it.base ?: it.surface } in entries ->
                    forms.dropLast(1).joinToString("") { it.surface } + (forms.last().base ?: forms.last().surface)

                first in entries -> first

                else -> null
            }
            matched?.let { DictionaryHit(it, it, listOf(DictionaryEntry(it, null, null, listOf(Sense("gloss"))))) }
        }

    private suspend fun chips(
        text: String,
        find: suspend (String, List<WordForm>) -> DictionaryHit?,
        language: String = "en",
    ) = DictionaryChips.of(text, language, emptyList(), find)

    @Test
    fun twoContentWordsGetAChipEach() = runTest {
        val chips = chips("objective channeling", dictionary("objective", "channeling"))
        assertEquals(listOf("objective", "channeling"), chips.map { it.text })
        assertEquals(0, DictionaryChips.first(chips))
    }

    @Test
    fun aPhraseInsideTheSelectionTakesThePlaceOfItsWords() = runTest {
        val chips = chips("pick up the phone", dictionary("pick up", "pick", "phone"))
        assertEquals(listOf("pick up", "phone"), chips.map { it.text })
    }

    @Test
    fun aPhraseWithTwoContentWordsComesFirstElseTheFirstEntry() = runTest {
        suspend fun first(text: String, vararg entries: String) = chips(text, dictionary(*entries)).let { chips ->
            DictionaryChips.first(chips)?.let { chips[it].text }
        }
        assertEquals("pick up", first("gladly pick up phones", "gladly", "pick up", "phones"))
        assertEquals("an article makes no phrase", "admire", first("admire the harbor", "admire", "the harbor"))
        assertEquals("nor do two prepositions", "harbor", first("in that harbor", "in that", "harbor"))
        assertEquals("harbor", first("zorple harbor boats", "harbor", "boats"))
        assertEquals(null, first("zorple blargs", "of"))
    }

    @Test
    fun aWholeSelectionIdiomGetsNoChips() = runTest {
        assertEquals(emptyList<DictionaryChip>(), chips("piece of cake", dictionary("piece of cake", "piece", "cake")))
    }

    @Test
    fun functionWordsGetNoChipAndWordsWithoutAnEntryAreMarked() = runTest {
        val chips = chips("the objective of channeling", dictionary("objective"))
        assertEquals(listOf("objective", "channeling"), chips.map { it.text })
        assertEquals(listOf(true, false), chips.map { it.hasEntry })
        assertEquals("a single content word gets none", emptyList<DictionaryChip>(), chips("to it", dictionary("it")))
    }

    @Test
    fun japaneseGetsAChipPerDictionaryWordWithoutParticles() = runTest {
        val chips = chips("日本語教室で勉強した", dictionary("日本語", "教室", "勉強"), "ja")
        assertEquals(listOf("日本語", "教室", "勉強"), chips.map { it.text })
        assertEquals(listOf(true, true, true), chips.map { it.hasEntry })
        val verb = chips("パンを食べました", dictionary("パン", "食べる"), "ja")
        assertEquals("an inflected verb, found in dictionary form", listOf("パン", "食べました"), verb.map { it.text })
        assertEquals(listOf(true, true), verb.map { it.hasEntry })
    }
}
