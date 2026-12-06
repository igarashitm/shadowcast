package io.github.igarashitm.shadowcast.lookup

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LookupUpdatesTest {
    private val english = LookupLanguage.ENGLISH
    private val request = LookupRequest("piece of cake", "It was a piece of cake.", null, english, english)
    private val loading = LookupStack.of(LookupCard(request, LookupStatus.Loading))
    private val spaces = WordBreaker { text, _ -> Regex("\\S+").findAll(text).map { it.range }.toList() }
    private val line = AnswerLine("Meaning", "very easy", english)

    private suspend fun LookupStack.after(vararg updates: LookupUpdate) =
        updates.fold(this) { stack, update -> LookupUpdates(spaces).change(request, update)(stack) }

    @Test
    fun aStreamingAnswerGetsItsWordsOnlyWhenComplete() = runTest {
        val streaming = loading.after(
            LookupUpdate.Answer(listOf(AnswerSection.Translation(listOf(line))), done = false),
        )
        val partial = streaming.top.status as LookupStatus.Answer
        assertTrue(partial.sections.single().lines.single().words.isEmpty())
        val done = streaming.after(LookupUpdate.Answer(listOf(AnswerSection.Translation(listOf(line))), done = true))
        assertEquals(
            listOf(0..3, 5..8),
            (done.top.status as LookupStatus.Answer).sections.single().lines.single().words,
        )
    }

    @Test
    fun noEntryKeepsItsTranslationSelectable() = runTest {
        val stack = loading.after(LookupUpdate.NoEntry("piece of cake", multiWord = true, translation = listOf(line)))
        val status = stack.top.status as LookupStatus.NoEntry
        assertEquals(listOf(0..3, 5..8), status.translation.single().words)
        assertEquals(status.translation, stack.top.doneLines)
    }

    @Test
    fun downloadsAndUnavailableAnswersShowOnTheCard() = runTest {
        assertEquals(LookupStatus.DownloadingModel, loading.after(LookupUpdate.DownloadingModel).top.status)
        assertEquals(
            LookupStatus.DownloadingTranslation(LookupLanguage.JAPANESE),
            loading.after(LookupUpdate.DownloadingTranslation(LookupLanguage.JAPANESE)).top.status,
        )
        assertEquals(
            LookupStatus.Unavailable(LookupMessage.GeminiBusy),
            loading.after(LookupUpdate.Unavailable(LookupMessage.GeminiBusy)).top.status,
        )
    }

    @Test
    fun limitedAndAskingKeepTheAnswerSoFar() = runTest {
        val answered = loading.after(
            LookupUpdate.Answer(listOf(AnswerSection.Dictionary("pack", listOf(line), "")), done = false),
            LookupUpdate.Limited(LookupMessage.GeminiOff),
            LookupUpdate.Asking(LookupSource.OnDevice("Qwen")),
        )
        assertEquals(LookupMessage.GeminiOff, answered.top.limited)
        val sections = (answered.top.status as LookupStatus.Answer).sections
        assertTrue(sections.first() is AnswerSection.Dictionary)
        assertEquals(LookupSource.OnDevice("Qwen"), (sections.last() as AnswerSection.Explanation).source)
    }

    @Test
    fun aCardTheUserWentOnFromIsLeftAlone() = runTest {
        val further = LookupRequest("cake", "a piece of cake", null, english, english)
        val stack = loading.push(LookupCard(further, LookupStatus.Loading))
        assertEquals(stack, stack.after(LookupUpdate.Unavailable(LookupMessage.GeminiBusy)))
        assertEquals(stack, LookupUpdates(spaces).failed(request, IllegalStateException("late"))(stack))
    }

    @Test
    fun anUnexpectedFailureSaysWhatWentWrong() {
        val failed = LookupUpdates(spaces).failed(request, IllegalStateException("model crashed"))(loading)
        assertEquals(LookupStatus.Unavailable(LookupMessage.Failed("model crashed")), failed.top.status)
        val unnamed = LookupUpdates(spaces).failed(request, IllegalStateException())(loading)
        assertEquals(LookupStatus.Unavailable(LookupMessage.Failed("IllegalStateException")), unnamed.top.status)
    }

    @Test
    fun wordsAreBrokenOnTheGivenDispatcherNotTheCallersThread() = runTest {
        val dispatched = mutableListOf<String>()
        var brokenOn: String? = null
        val worker = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                dispatched += "words"
                val thread = Thread {
                    block.run()
                }
                thread.name = "words-thread"
                thread.start()
            }
        }
        val recording = WordBreaker { text, language ->
            brokenOn = Thread.currentThread().name
            spaces.words(text, language)
        }
        LookupUpdates(
            recording,
            worker,
        ).change(request, LookupUpdate.Answer(listOf(AnswerSection.Translation(listOf(line))), done = true))
        assertEquals("words-thread", brokenOn)
        assertTrue(dispatched.isNotEmpty())
    }
}
