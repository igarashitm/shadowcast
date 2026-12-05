package io.github.igarashitm.shadowcast.lookup

import org.junit.Assert.assertEquals
import org.junit.Test

class LookupAnswerTest {
    @Test
    fun splitsLabelledFields() {
        val fields = LookupAnswer.parse(
            """
            **Meaning:** to understand how
            to do something.
            nuance: casual
            Japanese: コツをつかむ

            Example: I got the hang of it.
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                AnswerField("Meaning", "to understand how to do something."),
                AnswerField("Nuance", "casual"),
                AnswerField("Japanese", "コツをつかむ"),
                AnswerField("Example", "I got the hang of it."),
            ),
            fields,
        )
    }

    @Test
    fun readsFullWidthColonsAndJapaneseLabelsAsOnDeviceModelsWriteThem() {
        val fields = LookupAnswer.parse("意味：とても簡単なこと。\nNuance：くだけた慣用句。\n**例文**: It was a piece of cake.")
        assertEquals(
            listOf(
                AnswerField("Meaning", "とても簡単なこと。"),
                AnswerField("Nuance", "くだけた慣用句。"),
                AnswerField("Example", "It was a piece of cake."),
            ),
            fields,
        )
    }

    @Test
    fun keepsUnlabelledText() {
        assertEquals(listOf(AnswerField(null, "Just some text more")), LookupAnswer.parse("Just some text\nmore"))
        assertEquals(emptyList<AnswerField>(), LookupAnswer.parse("Meaning:   \n\n"))
    }

    @Test
    fun languages() {
        assertEquals(LookupLanguage.JAPANESE, LookupLanguage.of("ja"))
        assertEquals(LookupLanguage.ENGLISH, LookupLanguage.of("xx"))
        assertEquals("日本語 (Japanese)", LookupLanguage.JAPANESE.displayName)
        assertEquals("English", LookupLanguage.ENGLISH.displayName)
    }
}
