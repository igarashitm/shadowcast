package io.github.igarashitm.shadowcast.lookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The question "Ask Gemini" hands over (#89), which style opens Gemini, and the time away. */
class AskGeminiTest {
    private fun request(expression: String, context: String, answer: LookupLanguage) =
        LookupRequest(expression, context, "An episode about cooking", LookupLanguage.ENGLISH, answer)

    @Test
    fun anEnglishLookupAsksInEnglishWithItsPassage() {
        assertEquals(
            "What does \"piece of cake\" mean in this context?\n\n\"It was a piece of cake.\"",
            GeminiQuestion.of(request("piece of cake", "It was  a piece\nof cake.", LookupLanguage.ENGLISH)),
        )
    }

    @Test
    fun aJapaneseLookupAsksInJapanese() {
        assertEquals(
            "この文脈で「piece of cake」はどういう意味ですか？\n\n\"It was a piece of cake.\"",
            GeminiQuestion.of(request("piece of cake", "It was a piece of cake.", LookupLanguage.JAPANESE)),
        )
    }

    @Test
    fun anotherLookupLanguageIsNamedForTheAnswer() {
        val question = GeminiQuestion.of(request("cake", "A cake.", LookupLanguage.of("fr")))
        assertTrue(question, question.startsWith("What does \"cake\" mean in this context? Please answer in French."))
    }

    @Test
    fun aLearnerQuestionAsksForMeaningNuanceAndExamples() {
        assertEquals(
            """
            Explain "piece of cake" to a learner of English. Keep the answer short:
            - what it means in this context
            - its nuance or register, e.g. casual, formal or idiomatic
            - one or two example sentences

            "It was a piece of cake."
            """.trimIndent(),
            GeminiQuestion.of(
                request("piece of cake", "It was a piece of cake.", LookupLanguage.ENGLISH),
                QuestionStyle.LEARNER,
            ),
        )
    }

    @Test
    fun aJapaneseLearnerQuestionAsksForTranslatedExamplesInTheEpisodesLanguage() {
        assertEquals(
            """
            「piece of cake」について、英語学習者向けに短く説明してください。
            ・この文脈での意味
            ・ニュアンスや使う場面（くだけた表現か、改まった表現かなど）
            ・英語の例文を1〜2つ（それぞれ日本語訳つき）

            "It was a piece of cake."
            """.trimIndent(),
            GeminiQuestion.of(
                request("piece of cake", "It was a piece of cake.", LookupLanguage.JAPANESE),
                QuestionStyle.LEARNER,
            ),
        )
        val sameLanguage = LookupRequest("朝飯前", "", null, LookupLanguage.JAPANESE, LookupLanguage.JAPANESE)
        val question = GeminiQuestion.of(sameLanguage, QuestionStyle.LEARNER)
        assertTrue(question, question.startsWith("「朝飯前」について、日本語学習者向けに短く説明してください。\n"))
        assertTrue(question, question.endsWith("・例文を1〜2つ"))
    }

    @Test
    fun aLearnerQuestionInAnotherLanguageNamesItForTheAnswerAndTheTranslations() {
        val question =
            GeminiQuestion.of(request("cake", "A cake.", LookupLanguage.of("fr")), QuestionStyle.LEARNER)
        assertTrue(question, question.startsWith("Explain \"cake\" to a learner of English. Keep the answer short:\n"))
        assertTrue(question, "example sentences in English, each translated into French\n" in question)
        assertTrue(question, "Please answer in French.\n\n\"A cake.\"" in question)
    }

    @Test
    fun aLearnerQuestionNamesTheEpisodesLanguageAsTheOneBeingLearned() {
        for (answer in listOf(LookupLanguage.ENGLISH, LookupLanguage.of("fr"))) {
            val request = LookupRequest("朝飯前", "", null, LookupLanguage.JAPANESE, answer)
            val question = GeminiQuestion.of(request, QuestionStyle.LEARNER)
            assertTrue(
                question,
                question.startsWith("Explain \"朝飯前\" to a learner of Japanese. Keep the answer short:\n"),
            )
        }
    }

    @Test
    fun anUnknownQuestionStyleIsPlain() {
        assertEquals(QuestionStyle.PLAIN, QuestionStyle.fromSetting(""))
        assertEquals(QuestionStyle.PLAIN, QuestionStyle.fromSetting("Sideways"))
        assertEquals(QuestionStyle.LEARNER, QuestionStyle.fromSetting("LEARNER"))
    }

    @Test
    fun theEpisodeDescriptionIsNotSent() {
        assertFalse(GeminiQuestion.of(request("cake", "A cake.", LookupLanguage.ENGLISH)).contains("cooking"))
    }

    @Test
    fun withoutAPassageOnlyTheQuestionIsSent() {
        assertEquals(
            "What does \"cake\" mean in this context?",
            GeminiQuestion.of(request("cake", "  ", LookupLanguage.ENGLISH)),
        )
    }

    @Test
    fun aLongPassageIsTrimmedAroundTheExpression() {
        val before = "word ".repeat(300)
        val after = " thing".repeat(300)
        val passage = GeminiQuestion.passage("${before}a piece of cake$after", "piece of cake")
        assertTrue(passage.length <= GeminiQuestion.MAX_CONTEXT + 2)
        assertTrue(passage, passage.startsWith("…") && passage.endsWith("…"))
        assertTrue(passage.contains("a piece of cake"))
    }

    @Test
    fun anExpressionNearTheStartKeepsTheStart() {
        val passage = GeminiQuestion.passage("Piece of cake," + " more".repeat(300), "piece of cake")
        assertTrue(passage, passage.startsWith("Piece of cake,"))
        assertTrue(passage.endsWith("…"))
    }

    @Test
    fun anExpressionNearTheEndKeepsTheEnd() {
        val passage = GeminiQuestion.passage("more ".repeat(300) + "piece of cake.", "piece of cake")
        assertTrue(passage, passage.startsWith("…"))
        assertTrue(passage.endsWith("piece of cake."))
    }

    @Test
    fun aPassageWithoutTheExpressionIsTrimmedFromTheStart() {
        val passage = GeminiQuestion.passage("start " + "more ".repeat(300), "cake")
        assertTrue(passage.startsWith("start "))
        assertTrue(passage.endsWith("…"))
    }

    @Test
    fun aLongSelectionIsClipped() {
        val question = GeminiQuestion.of(request("word ".repeat(100), "", LookupLanguage.ENGLISH))
        assertTrue(question.length < GeminiQuestion.MAX_EXPRESSION + 60)
    }

    @Test
    fun anUnknownOrEmptyStyleSettingIsPlain() {
        assertEquals(GeminiStyle.PLAIN, GeminiStyle.fromSetting(""))
        assertEquals(GeminiStyle.PLAIN, GeminiStyle.fromSetting("Sideways"))
        assertEquals(GeminiStyle.SIDE_BY_SIDE, GeminiStyle.fromSetting("SIDE_BY_SIDE"))
    }

    @Test
    fun theTimeAwayIsReportedOnceForTheLatestHandOff() {
        var now = 1_000L
        val clock = AwayClock { now }
        assertNull(clock.back())
        clock.left(GeminiStyle.PLAIN)
        now = 2_000L
        clock.left(GeminiStyle.SEPARATE_WINDOW)
        now = 9_500L
        assertEquals(GeminiStyle.SEPARATE_WINDOW to 7_500L, clock.back())
        assertNull(clock.back())
    }
}
