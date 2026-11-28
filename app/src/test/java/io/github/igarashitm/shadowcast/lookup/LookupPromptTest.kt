package io.github.igarashitm.shadowcast.lookup

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookupPromptTest {
    @Test
    fun includesExpressionAndContext() {
        val prompt = LookupPrompt.build("wrap your head around", "It took me a while to wrap my head around it.")
        assertTrue(prompt.contains("\"wrap your head around\""))
        assertTrue(prompt.contains("It took me a while"))
        assertFalse(prompt.contains("Japanese"))
        assertTrue(prompt.contains("Meaning:") && prompt.contains("Nuance:") && prompt.contains("Example:"))
    }

    @Test
    fun canAskForAnotherLanguage() {
        val prompt = LookupPrompt.build("x", "y", answerIn = "Japanese")
        assertTrue(prompt.lines().last().startsWith("Write the explanations in Japanese"))
    }

    @Test
    fun longContextIsTrimmed() {
        val prompt = LookupPrompt.build("x", "word ".repeat(2_000))
        assertTrue("length ${prompt.length}", prompt.length < 2_000)
    }

    @Test
    fun episodeDescriptionAddsContext() {
        val prompt = LookupPrompt.build(
            "NHS",
            "The NHS is busy.",
            about =
                "Health news:\n  hospitals " + "x".repeat(1_000),
        )
        val line = prompt.lines()[1]
        assertTrue(line, line.startsWith("The episode is about: \"Health news: hospitals x"))
        assertTrue(line, line.length < 450)
        assertFalse(LookupPrompt.build("NHS", "The NHS is busy.", about = " ").contains("The episode is about"))
        assertTrue(prompt.lines().none { it.startsWith(" ") })
    }

    @Test
    fun namesTheExpressionsLanguageWhenItIsNotEnglish() {
        val prompt = LookupPrompt.build("支流", "支流は本流に注ぐ川です。", source = LookupLanguage.JAPANESE)

        assertTrue(prompt.lines().first(), prompt.lines().first().contains("language learner"))
        assertTrue(prompt.contains("Explain the Japanese expression \"支流\" as it is used in this passage:"))
        assertTrue(prompt.contains("Example: <one short new example sentence in Japanese>"))
        assertFalse(prompt.contains("learner of English"))
    }

    @Test
    fun directAnswerKeepsTheExampleInTheExpressionsLanguage() {
        val prompt = LookupPrompt.build("支流", "y", answerIn = "Korean", source = LookupLanguage.JAPANESE)
        assertTrue(prompt.lines().last().endsWith("the example sentence in Japanese."))
    }
}
