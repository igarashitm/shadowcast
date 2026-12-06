package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.dictionary.DictionaryEntry
import io.github.igarashitm.shadowcast.dictionary.Sense
import io.github.igarashitm.shadowcast.lookup.SensePick.Choice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SensePickTest {
    private val entries = listOf(
        DictionaryEntry("piece of cake", null, "phrase", listOf(Sense("朝飯前 (のこと)。"))),
        DictionaryEntry(
            "piece of cake",
            null,
            "noun",
            listOf(Sense("〔simple or easy job〕お茶の子"), Sense("〔a slice of cake〕ケーキ一切れ")),
        ),
    )
    private val senses = SensePick.number(entries)

    @Test
    fun sensesAreNumberedAcrossEntries() {
        assertEquals(listOf(1, 2, 3), senses.map { it.number })
        assertEquals(1 to 1, senses[2].entry to senses[2].sense)
        assertEquals("〔a slice of cake〕ケーキ一切れ", senses[2].gloss)
    }

    @Test
    fun thePromptListsTheSensesWithTheirEnglishLabels() {
        val prompt = SensePick.prompt("piece of cake", "The exam was a piece of cake.", LookupLanguage.ENGLISH, senses)
        assertTrue(prompt, prompt.contains("\"The exam was a piece of cake.\""))
        assertTrue(prompt, prompt.contains("2. 〔simple or easy job〕お茶の子"))
        assertTrue(prompt, prompt.contains("Sense: <the number of the sense that fits, or none>"))
    }

    @Test
    fun readsANumberAndItsReason() {
        assertEquals(
            Choice.Sense(1, "The exam was easy."),
            SensePick.parse("Sense: 1\nReason: The exam was easy.", senses.size),
        )
    }

    @Test
    fun readsNone() {
        assertEquals(Choice.None, SensePick.parse("Sense: none\nReason: It's about a bakery.", senses.size))
    }

    @Test
    fun aNumberOutOfRangeOrNoAnswerIsUnreadable() {
        assertEquals(Choice.Unreadable, SensePick.parse("Sense: 7\nReason: x", senses.size))
        assertEquals(Choice.Unreadable, SensePick.parse("Sense: 0", senses.size))
        assertEquals(Choice.Unreadable, SensePick.parse("I think it means easy.", senses.size))
    }

    @Test
    fun extraTextAroundTheAnswerIsIgnored() {
        assertEquals(
            Choice.Sense(2, "It means an easy job here."),
            SensePick.parse(
                "Sure! Here's my answer.\n**Sense:** 2\n**Reason:** It means an easy job here.\nHope this helps",
                senses.size,
            ),
        )
        assertEquals("a bare number", Choice.Sense(3, null), SensePick.parse("3", senses.size))
        assertEquals("full-width colon", Choice.Sense(1, null), SensePick.parse("Sense：1", senses.size))
    }
}
