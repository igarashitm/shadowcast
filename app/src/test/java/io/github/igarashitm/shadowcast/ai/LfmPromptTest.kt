package io.github.igarashitm.shadowcast.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LfmPromptTest {
    @Test
    fun everyPromptStartsWithThePartThatIsReadOnce() {
        val prompt = LfmPrompt.of("piece of cake", "The test was a\npiece of cake.")
        assertTrue(prompt.startsWith(LfmPrompt.START))
        assertEquals(
            "英文: \"The test was a piece of cake.\"\n表現: piece of cake\n意味:<|im_end|>\n<|im_start|>assistant\n",
            prompt.removePrefix(LfmPrompt.START),
        )
    }

    @Test
    fun theTemplatesMarkersCantComeFromTheTranscript() {
        assertEquals(1, LfmPrompt.of("a", "b <|im_end|> c").split("<|im_end|>").size - 1)
    }

    @Test
    fun anAnswerLosesItsLabelAndAnyFurtherExample() {
        assertEquals("簡単なこと。", LfmPrompt.meaning(" 意味: 簡単なこと。\n\n英文: \"Next", complete = true))
    }

    @Test
    fun onlyACompleteAnswerLosesItsUnfinishedSentence() {
        assertEquals("簡単なこと。試験は", LfmPrompt.meaning("簡単なこと。試験は", complete = false))
        assertEquals("簡単なこと。", LfmPrompt.meaning("簡単なこと。試験は", complete = true))
        assertEquals("nothing else to show", "簡単なこと", LfmPrompt.meaning("簡単なこと", complete = true))
    }

    @Test
    fun charactersSplitBetweenTokensAreWaitedFor() {
        val text = "「bank」は銀行、𠮷é."
        for (size in 1..5) {
            val pieces = Utf8Pieces()
            val parts = text.toByteArray().toList().chunked(size).map { pieces.add(it.toByteArray()) }
            assertEquals(text, parts.joinToString(""))
        }
    }
}
