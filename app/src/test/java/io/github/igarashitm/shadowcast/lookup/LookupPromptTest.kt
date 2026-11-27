package io.github.igarashitm.shadowcast.lookup

import org.junit.Assert.assertTrue
import org.junit.Test

class LookupPromptTest {
    @Test
    fun includesExpressionAndContext() {
        val prompt = LookupPrompt.build("wrap your head around", "It took me a while to wrap my head around it.")
        assertTrue(prompt.contains("\"wrap your head around\""))
        assertTrue(prompt.contains("It took me a while"))
        assertTrue(prompt.contains("Japanese:"))
    }

    @Test
    fun longContextIsTrimmed() {
        val prompt = LookupPrompt.build("x", "word ".repeat(2_000))
        assertTrue("length ${prompt.length}", prompt.length < 2_000)
    }
}
