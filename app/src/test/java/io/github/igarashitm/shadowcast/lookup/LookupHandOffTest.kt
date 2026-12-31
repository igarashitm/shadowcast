package io.github.igarashitm.shadowcast.lookup

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** A lookup card once its answer was stopped for Gemini (#89): what it shows, and that the stopped lookup can't change it. */
class LookupHandOffTest {
    private val request =
        LookupRequest("piece of cake", "It was a piece of cake.", null, LookupLanguage.ENGLISH, LookupLanguage.JAPANESE)
    private val dictionary = AnswerSection.Dictionary(
        "en-ja",
        listOf(AnswerLine("意味", "朝飯前", LookupLanguage.JAPANESE)),
        "CC BY-SA",
    )
    private val asked = listOf(AnswerLine.note(AnswerNote.AskedGemini))
    private val qwen = LookupSource.OnDevice("Qwen")

    private fun stack(status: LookupStatus) = LookupStack.of(LookupCard(request, status))

    @Test
    fun aHalfAnswerBecomesAskedGeminiAndTheDictionaryStays() {
        val half = AnswerSection.Explanation(qwen, listOf(AnswerLine("Meaning", "very ea", LookupLanguage.ENGLISH)))
        val card = stack(LookupStatus.Answer(listOf(dictionary, half), done = false)).handOff().top
        assertEquals(
            LookupStatus.Answer(listOf(dictionary, AnswerSection.Explanation(qwen, asked)), done = true),
            card.status,
        )
        assertTrue(card.handedOff)
    }

    @Test
    fun aSensePickStillComingAlsoSaysAskedGemini() {
        val pick = AnswerSection.InContext(qwen, emptyList())
        val card = stack(LookupStatus.Answer(listOf(dictionary, pick), done = false)).handOff().top
        assertEquals(
            listOf(dictionary, AnswerSection.InContext(qwen, asked)),
            (card.status as LookupStatus.Answer).sections,
        )
    }

    @Test
    fun withNothingYetTheCardGetsAnAskedGeminiSection() {
        val expected = LookupStatus.Answer(listOf(AnswerSection.Explanation(LookupSource.Other, asked)), done = true)
        assertEquals(expected, stack(LookupStatus.Loading).handOff().top.status)
        assertEquals(
            LookupStatus.Answer(listOf(dictionary, AnswerSection.Explanation(LookupSource.Other, asked)), done = true),
            stack(LookupStatus.Answer(listOf(dictionary), done = false)).handOff().top.status,
        )
    }

    @Test
    fun aFinishedAnswerStaysAsItIs() {
        val done = LookupStatus.Answer(listOf(dictionary, AnswerSection.Explanation(qwen, emptyList())), done = true)
        assertSame(done, stack(done).handOff().top.status)
    }

    @Test
    fun aLateTokenAfterTheHandOffNeverLandsOnTheCard() = runBlocking {
        val updates = LookupUpdates({ _, _ -> emptyList() })
        val handedOff = stack(
            LookupStatus.Answer(listOf(dictionary, AnswerSection.Explanation(qwen, emptyList())), false),
        )
            .handOff()
        val late = LookupUpdate.Answer(
            listOf(
                dictionary,
                AnswerSection.Explanation(qwen, listOf(AnswerLine("Meaning", "very easy", LookupLanguage.ENGLISH))),
            ),
            done = true,
        )
        for (update in listOf(late, LookupUpdate.Asking(qwen), LookupUpdate.Limited(LookupMessage.GeminiOff))) {
            assertEquals(handedOff, updates.change(request, update)(handedOff))
        }
        assertEquals(handedOff, updates.failed(request, IllegalStateException("late"))(handedOff))
    }

    @Test
    fun aNewLookupOfTheSameWordAnswersAgain() = runBlocking {
        val handedOff = stack(LookupStatus.Loading).handOff()
        val again = handedOff.push(LookupCard(request, LookupStatus.Loading))
        val answer = LookupUpdate.Answer(listOf(dictionary), done = false)
        val updated = LookupUpdates({ _, _ -> emptyList() }).change(request, answer)(again)
        assertFalse(updated.top.handedOff)
        assertEquals(LookupStatus.Answer(listOf(dictionary), done = false), updated.top.status)
    }

    /** While the translation is being made; a finished one stays, as a finished answer does. */
    @Test
    fun aSentenceStillBeingTranslatedSaysAskedGemini() {
        val sentence = AnswerSection.Sentence(qwen, emptyList())
        val card = stack(LookupStatus.Answer(listOf(dictionary, sentence), done = false)).handOff().top
        assertEquals(LookupStatus.Answer(listOf(dictionary, sentence.copy(lines = asked)), done = true), card.status)
    }
}
