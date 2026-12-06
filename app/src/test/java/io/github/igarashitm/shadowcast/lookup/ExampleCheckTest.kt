package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.language.WordForm
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleCheckTest {
    @Test
    fun anEnglishExampleUsesTheExpressionInAnyForm() {
        val formTable = { word: String -> if (word == "got") listOf("get") else emptyList() }
        assertTrue(
            "an irregular form, from the form table",
            ExampleCheck.uses("I finally got the hang of it.", "get the hang of", "en", lemmas = formTable),
        )
        assertFalse(
            "without the form table",
            ExampleCheck.uses("I finally got the hang of it.", "get the hang of", "en"),
        )
        assertTrue("a regular form", ExampleCheck.uses("She is getting the hang of it.", "get the hang of", "en"))
        assertTrue(ExampleCheck.uses("The test was a piece of cake.", "piece of cake", "en"))
        assertTrue(ExampleCheck.uses("She runs a bakery.", "run", "en"))
    }

    @Test
    fun anExplanationInTheExampleFieldIsCaught() {
        assertFalse(ExampleCheck.uses("This idiom means something is very easy to do.", "piece of cake", "en"))
        assertFalse("the words must come in order", ExampleCheck.uses("Cake is a piece of art.", "piece of cake", "en"))
    }

    @Test
    fun aJapaneseExampleUsesTheWordOrItsDictionaryForm() {
        val forms =
            listOf(WordForm("食べ", "食べる", "タベ", "動詞"), WordForm("まし", "ます", "マシ", "助動詞"), WordForm("た", "た", "タ", "助動詞"))
        assertTrue(ExampleCheck.uses("毎朝パンを食べる。", "食べました", "ja", forms))
        assertTrue(ExampleCheck.uses("昨日は寿司を食べた。", "食べました", "ja", forms))
        assertFalse(ExampleCheck.uses("「食事をする」という意味です。", "食べました", "ja", forms))
    }
}
