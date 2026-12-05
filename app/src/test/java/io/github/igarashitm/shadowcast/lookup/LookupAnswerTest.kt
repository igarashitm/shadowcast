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

    @Test
    fun repeatedFieldsKeepTheirFirstOccurrenceWhicheverLanguageTheLabelIsIn() {
        val answer = """
            意味: とても簡単なこと。
            ニュアンス: くだけた言い方。
            Meaning: something very easy.
            it is easy
            例文: The test was a piece of cake.
            Nuance: casual.
            意味: もう一度。
        """.trimIndent()
        val read = LookupAnswer.read(answer)
        assertEquals(
            listOf(
                AnswerField("Meaning", "とても簡単なこと。"),
                AnswerField("Nuance", "くだけた言い方。"),
                AnswerField("Example", "The test was a piece of cake."),
            ),
            read.fields,
        )
        assertEquals(listOf("Meaning", "Nuance"), read.dropped)
        assertEquals(read.fields, LookupAnswer.parse(answer))
    }

    @Test
    fun anAnswerEndsOnceAllThreeFieldsAreFilled() {
        val read = LookupAnswer.read(
            "Meaning: easy\nNuance: casual\nExample: It was a piece of cake.\nJapanese: 朝飯前\nmore",
        )
        assertEquals(listOf("Meaning", "Nuance", "Example"), read.fields.map { it.label })
        assertEquals("It was a piece of cake.", read.fields.last().value)
        assertEquals(listOf("Japanese"), read.dropped)
    }

    @Test
    fun anEmptyFieldCanBeFilledByALaterOne() {
        assertEquals(
            listOf(AnswerField("Meaning", "very easy"), AnswerField("Nuance", "casual")),
            LookupAnswer.read("Meaning:\nNuance: casual\n意味: very easy").fields.sortedBy { it.label },
        )
    }

    @Test
    fun aRepeatStillStreamingIsNotShown() {
        assertEquals(
            listOf("Meaning", "Nuance"),
            LookupAnswer.parse("Meaning: easy\nNuance: casual\n意味: ちが").map { it.label },
        )
    }
}
