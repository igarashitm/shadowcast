package io.github.igarashitm.shadowcast.language

import io.github.igarashitm.shadowcast.dictionary.DictionaryRouting
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseReadingTest {
    private fun reading(text: String) = JapaneseReading.of(text, JapaneseWords.words(text).flatMap { it.forms })

    @Test
    fun katakanaBecomesHiragana() {
        assertEquals("こうどう", JapaneseReading.hiragana("コウドウ"))
        assertEquals("らーめん", JapaneseReading.hiragana("ラーメン"))
        assertEquals("ゔぁ", JapaneseReading.hiragana("ヴァ"))
        assertEquals("abc", JapaneseReading.hiragana("abc"))
    }

    @Test
    fun selectionsGetOneReading() {
        assertEquals("こうどう", reading("行動"))
        assertEquals("たべました", reading("食べました"))
        assertEquals("こうどうをおこす", reading("行動を起こす"))
        assertEquals("行動(こうどう)", JapaneseReading.withReading("行動", reading("行動")))
        assertEquals("brackets aren't part of the reading", "こうどう", reading("「行動」"))
    }

    @Test
    fun kanaNeedsNoReading() {
        assertNull(reading("たべる"))
        assertNull(reading("ラーメン"))
        assertTrue(JapaneseReading.isKana("ラーメン・たべる"))
        assertFalse(JapaneseReading.isKana("食べる"))
        assertNull(JapaneseReading.of("", emptyList()))
        assertNull(JapaneseReading.of("行動", emptyList()))
        assertEquals("たべる", JapaneseReading.withReading("たべる", null))
    }

    @Test
    fun theLookupLanguagePicksThePack() {
        val both = setOf("ja-ja", "ja-en")
        assertEquals("ja-en", DictionaryRouting.route("ja", "en", both)?.packId)
        assertEquals("ja-ja", DictionaryRouting.route("ja", "ja", both)?.packId)
        assertEquals(DictionaryRouting.Route("ja-ja", true), DictionaryRouting.route("ja", "en", setOf("ja-ja")))
    }

    @Test
    fun aDictionaryGroundsThePrompt() {
        val prompt = LookupPrompt.build(
            "行動",
            "すぐに行動を起こすべきだ。",
            source = LookupLanguage.JAPANESE,
            senses = listOf("action; conduct; behaviour", "move; movement", "x".repeat(300), "4", "5", "6"),
        )
        assertTrue(
            prompt,
            prompt.contains("A dictionary lists these senses:\n1. action; conduct; behaviour\n2. move; movement"),
        )
        assertTrue(prompt, prompt.contains("Which sense fits this passage? Base the meaning on it."))
        assertTrue(prompt, prompt.contains("3. " + "x".repeat(200) + "…"))
        assertFalse(prompt, prompt.contains("6. 6"))
        assertTrue(prompt.contains("in one or two plain English sentences>"))
        val direct = LookupPrompt.build("行動", "行動する。", answerIn = "Japanese", source = LookupLanguage.JAPANESE)
        assertTrue(
            direct,
            direct.contains("Meaning: <what the expression means in this passage, in one or two plain sentences>"),
        )
        assertFalse(direct, direct.contains("dictionary lists"))
    }
}
