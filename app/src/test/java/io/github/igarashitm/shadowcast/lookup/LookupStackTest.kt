package io.github.igarashitm.shadowcast.lookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LookupStackTest {
    /** Splits at spaces, and Japanese at fixed words, standing in for ICU's dictionary-based iterator. */
    private val breaker = WordBreaker { text, language ->
        val words = if (language ==
            "ja"
        ) {
            listOf("支流", "は", "本流", "に", "注ぐ", "川")
        } else {
            Regex("[\\w']+").findAll(text).map { it.value }.toList()
        }
        var from = 0
        words.mapNotNull { word ->
            val at = text.indexOf(word, from).takeIf { it >= 0 } ?: return@mapNotNull null
            from = at + word.length
            at until from
        }
    }

    private val english = LookupLanguage.ENGLISH
    private val japanese = LookupLanguage.JAPANESE

    private fun request(expression: String, source: LookupLanguage = english, answer: LookupLanguage = japanese) =
        LookupRequest(expression, "The cascade fed a tributary.", "About rivers", source, answer)

    private fun answered(request: LookupRequest, vararg lines: AnswerLine) =
        LookupCard(request, LookupStatus.Answer(lines.toList().withWords(breaker), done = true))

    private val root = answered(
        request("cascade"),
        AnswerLine("意味", "支流は本流に注ぐ川です。", japanese),
        AnswerLine("例文", "Water ran down the cascade, then into a tributary.", english),
        AnswerLine(null, "Machine translation only: offline", null),
    )

    @Test
    fun japaneseWordsComeFromTheBreakerNotFromSpaces() {
        assertEquals(listOf(0..1, 2..2, 3..4, 5..5, 6..7, 8..8), root.doneLines!![0].words)
        assertTrue(root.doneLines!![2].words.isEmpty())
    }

    @Test
    fun selectingJapaneseLooksUpJapaneseInJapanese() {
        val stack = LookupStack.of(root).select(0, 2).dragTo(0, 4)

        assertEquals("本流に注ぐ", stack.selectedText)
        val nested = stack.nestedRequest()!!
        assertEquals("本流に注ぐ", nested.expression)
        assertEquals(japanese, nested.source)
        assertEquals(japanese, nested.answer)
        assertEquals("支流は本流に注ぐ川です。", nested.context)
        assertEquals("About rivers", nested.about)
    }

    @Test
    fun selectingTheEnglishExampleLooksUpEnglishInEnglish() {
        val nested = LookupStack.of(root).select(1, 8).nestedRequest()!!

        assertEquals("tributary", nested.expression)
        assertEquals(english, nested.source)
        assertEquals(english, nested.answer)
    }

    @Test
    fun selectionTrimsPunctuationAndKeepsTheTextBetweenWords() {
        val stack = LookupStack.of(root).select(1, 4).dragTo(1, 6)
        assertEquals("cascade, then into", stack.selectedText)
    }

    @Test
    fun notesAndUnfinishedAnswersCannotBeSelected() {
        assertNull(LookupStack.of(root).select(2, 0).selection)
        val loading =
            LookupCard(request("x"), LookupStatus.Answer(listOf(AnswerLine(null, "partial", english)), done = false))
        assertNull(LookupStack.of(loading).select(0, 0).selection)
        assertNull(LookupStack.of(root).nestedRequest())
    }

    @Test
    fun draggingOntoAnotherLineOrTappingWithoutSelectionChangesNothing() {
        val stack = LookupStack.of(root).select(0, 1)
        assertSame(stack, stack.dragTo(1, 3))
        assertNull(LookupStack.of(root).adjust(0, 2).selection)
    }

    @Test
    fun tapMovesTheNearerEnd() {
        val stack = LookupStack.of(root).select(0, 1).dragTo(0, 4).adjust(0, 0)
        assertEquals(0..4, stack.selection!!.words.range)
        assertEquals(0..1, stack.clearSelection().select(0, 0).adjust(0, 1).selection!!.words.range)
    }

    @Test
    fun cardsStackAndTheTrailJumpsBack() {
        val second = LookupCard(request("tributary", english, english), LookupStatus.Loading)
        val third = LookupCard(request("本流", japanese, japanese), LookupStatus.Loading)
        val stack = LookupStack.of(root).select(0, 0).push(second).push(third)

        assertEquals(listOf("cascade", "tributary", "本流"), stack.trail)
        assertNull(stack.selection)
        assertTrue(stack.canGoBack)
        assertEquals(listOf("cascade", "tributary"), stack.back()!!.trail)
        assertEquals(listOf("cascade"), stack.backTo(0).trail)
        assertFalse(stack.backTo(0).canGoBack)
        assertNull(stack.backTo(0).back())
        assertEquals(stack.trail, stack.backTo(9).trail)
    }

    @Test
    fun lateUpdatesForACardLeftBehindAreDropped() {
        val second = LookupCard(request("tributary", english, english), LookupStatus.Loading)
        val stack = LookupStack.of(root).push(second)
        val done = LookupStatus.Answer(emptyList(), done = true)

        assertEquals(done, stack.withStatus(second.request, done).top.status)
        val back = stack.back()!!
        assertSame(back, back.withStatus(second.request, done))
    }

    @Test
    fun depthIsBoundedByDroppingTheOldest() {
        var stack = LookupStack.of(root)
        repeat(LookupStack.MAX_DEPTH + 5) { stack = stack.push(LookupCard(request("w$it"), LookupStatus.Loading)) }

        assertEquals(LookupStack.MAX_DEPTH, stack.cards.size)
        assertEquals("w${LookupStack.MAX_DEPTH + 4}", stack.top.request.expression)
    }

    @Test
    fun wordNearFindsTheWordUnderOrBesideAnOffset() {
        val words = listOf(0..4, 7..11, 13..13)
        assertEquals(0, wordNear(words, 2))
        assertEquals(0, wordNear(words, 5))
        assertEquals(1, wordNear(words, 6))
        assertEquals(2, wordNear(words, 40))
        assertEquals(0, wordNear(words, -3))
        assertNull(wordNear(emptyList(), 0))
    }

    @Test
    fun theLimitedMarkGoesOnTheCardItAnswers() {
        val request = LookupRequest("hang", "get the hang", null, LookupLanguage.ENGLISH, LookupLanguage.ENGLISH)
        val other = request.copy(expression = "other")
        val stack = LookupStack.of(LookupCard(request, LookupStatus.Loading))
        assertEquals(LookupMessage.GeminiOff, stack.withLimited(request, LookupMessage.GeminiOff).top.limited)
        assertEquals(
            "a late update for another card is dropped",
            null,
            stack.withLimited(other, LookupMessage.GeminiOff).top.limited,
        )
    }
}
