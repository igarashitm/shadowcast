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
                AnswerField("Example", "The test was a piece of cake."),
            ),
            read.fields,
        )
        assertEquals("a nuance isn't a repeat", listOf("Meaning", "Meaning"), read.dropped)
        assertEquals(read.fields, LookupAnswer.parse(answer))
    }

    @Test
    fun anAnswerEndsOnceBothFieldsAreFilled() {
        val read = LookupAnswer.read(
            "Meaning: easy\nNuance: casual\nExample: It was a piece of cake.\nJapanese: 朝飯前\nmore",
        )
        assertEquals(listOf("Meaning", "Example"), read.fields.map { it.label })
        assertEquals("It was a piece of cake.", read.fields.last().value)
        assertEquals(listOf("Japanese"), read.dropped)
    }

    @Test
    fun anEmptyFieldCanBeFilledByALaterOne() {
        assertEquals(
            listOf(AnswerField("Meaning", "very easy")),
            LookupAnswer.read("Meaning:\nNuance: casual\n意味: very easy").fields,
        )
    }

    @Test
    fun aRepeatStillStreamingIsNotShown() {
        assertEquals(
            listOf(AnswerField("Meaning", "easy")),
            LookupAnswer.parse("Meaning: easy\n意味: ちが"),
        )
    }

    @Test
    fun aStrayNuanceIsLeftOutWithItsContinuationLines() {
        val english = "Meaning: very easy.\n**Nuance:** casual,\noften said to cheer.\nExample: A piece of cake!"
        val japanese = "意味：とても簡単なこと。\nニュアンス：くだけた表現で、\n励ますときに使う。\n例文：A piece of cake!"
        val example = AnswerField("Example", "A piece of cake!")
        assertEquals(listOf(AnswerField("Meaning", "very easy."), example), LookupAnswer.parse(english))
        assertEquals(listOf(AnswerField("Meaning", "とても簡単なこと。"), example), LookupAnswer.parse(japanese))
        assertEquals(emptyList<String>(), LookupAnswer.read(english).dropped)
        val last = LookupAnswer.read("Meaning: easy\nExample: A piece of cake!\nニュアンス: 口語。\nくだけた。")
        assertEquals(listOf(AnswerField("Meaning", "easy"), example), last.fields)
    }

    @Test
    fun aLabelStillStreamingIsHeldBack() {
        for (part in listOf("M", "Meaning", "**Mean", "意")) assertEquals("", LookupAnswer.withoutPartialLabel(part))
        for (part in listOf("Nu", "**Nuance**", "ニュアン", "exam")) {
            assertEquals("Meaning: easy\n", LookupAnswer.withoutPartialLabel("Meaning: easy\n$part"))
        }
        for (text in listOf("Meaning: M", "Meaning: easy\nMeant well", "Just text")) {
            assertEquals(text, LookupAnswer.withoutPartialLabel(text))
        }
    }
}
