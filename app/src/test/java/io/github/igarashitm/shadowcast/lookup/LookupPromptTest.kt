package io.github.igarashitm.shadowcast.lookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookupPromptTest {
    @Test
    fun includesExpressionAndContext() {
        val prompt = LookupPrompt.build("wrap your head around", "It took me a while to wrap my head around it.")
        assertTrue(prompt.contains("\"wrap your head around\""))
        assertTrue(prompt.contains("It took me a while"))
        assertFalse(prompt.contains("Japanese"))
        assertTrue(prompt.contains("Meaning:") && prompt.contains("Example:"))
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
        assertTrue(
            prompt.contains("Example: <one new sentence in Japanese that uses the expression, with no explanation>"),
        )
        assertFalse(prompt.contains("learner of English"))
    }

    @Test
    fun directAnswerKeepsTheExampleInTheExpressionsLanguage() {
        val prompt = LookupPrompt.build("支流", "y", answerIn = "Korean", source = LookupLanguage.JAPANESE)
        assertTrue(prompt.lines().last().endsWith("the example sentence in Japanese."))
    }

    @Test
    fun anExampleIsAskedForOnlyInTheExpressionsOwnLanguage() {
        val across = LookupPrompt.build("piece of cake", "x", answerIn = "Japanese", withExample = false)
        assertFalse(across, across.contains("Example:"))
        assertTrue(
            across.lines().last(),
            across.lines().last() == "Write the explanations in Japanese, keeping the labels in English.",
        )
        val same = LookupPrompt.build("piece of cake", "x")
        assertTrue(same.contains("Example: <one new sentence that uses the expression, with no explanation>"))
    }

    @Test
    fun theFieldsAreStrictlyDefined() {
        val prompt = LookupPrompt.build("piece of cake", "x")
        assertTrue(
            prompt.contains(
                "Meaning: <what the expression means in this passage, in one or two plain English sentences>",
            ),
        )
    }

    @Test
    fun noPathAsksForTheNuanceOrRegister() {
        val ja = LookupLanguage.JAPANESE
        val prompts = listOf(
            LookupPrompt.build("piece of cake", "x"),
            LookupPrompt.build("piece of cake", "x", withExample = false),
            LookupPrompt.build("piece of cake", "x", answerIn = "Japanese", withExample = false),
            LookupPrompt.build("支流", "x", answerIn = "Japanese", source = ja),
            LookupPrompt.translation("piece of cake", "Meaning: very easy", ja),
            LookupPrompt.translation("支流", "Meaning: a tributary\nExample: 支流です。", ja, ja),
        )
        for (prompt in prompts) {
            assertFalse(prompt, Regex("nuance|register|casual|formal", RegexOption.IGNORE_CASE).containsMatchIn(prompt))
            assertTrue(prompt, prompt.contains("Meaning: <"))
        }
    }

    @Test
    fun aStrayNuanceIsNotHandedOnToTheTranslation() {
        assertEquals(
            "Meaning: very easy\nExample: It was a piece of cake.",
            LookupPrompt.answerFields(
                "Meaning: very easy\nNuance: casual\nand friendly\nExample: It was a piece of cake.",
            ),
        )
        assertNull(LookupPrompt.answerFields("Nuance: casual"))
    }

    @Test
    fun theSelfTranslationLeavesOutAnExampleThereIsNone() {
        val prompt = LookupPrompt.translation(
            "piece of cake",
            "Meaning: very easy",
            LookupLanguage.JAPANESE,
        )
        assertFalse(prompt, prompt.contains("Example"))
    }

    @Test
    fun aPartsSensesOnlyHelpWithThatPart() {
        val senses = listOf("to put words on paper")
        val whole = LookupPrompt.build("cheerful writing", "x", senses = senses)
        assertTrue(whole.contains("A dictionary lists these senses:\n1. to put words on paper\nWhich sense fits"))

        val part = LookupPrompt.build("cheerful writing", "x", senses = senses, sensesOf = "writing")
        assertTrue(part.contains("only for its part \"writing\":\n1. to put words on paper\n"))
        assertTrue(part.contains("Explain what the whole expression \"cheerful writing\" means"))
        assertFalse(part.contains("Which sense fits"))
        assertFalse(part.contains("Base the meaning on it"))
    }
}
