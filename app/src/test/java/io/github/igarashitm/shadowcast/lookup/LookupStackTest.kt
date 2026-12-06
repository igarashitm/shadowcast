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

    private fun answered(request: LookupRequest, vararg lines: AnswerLine) = LookupCard(
        request,
        LookupStatus.Answer(listOf(AnswerSection.Translation(lines.toList().withWords(breaker))), done = true),
    )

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
            LookupCard(
                request("x"),
                LookupStatus.Answer(
                    listOf(AnswerSection.Translation(listOf(AnswerLine(null, "partial", english)))),
                    done = false,
                ),
            )
        assertNull(LookupStack.of(loading).select(0, 0).selection)
        assertNull(LookupStack.of(root).nestedRequest())
    }

    @Test
    fun draggingOntoAnotherLineChangesNothing() {
        val stack = LookupStack.of(root).select(0, 1)
        assertSame(stack, stack.dragTo(1, 3))
        assertNull(LookupStack.of(root).dragTo(0, 2).selection)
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
    fun anAnswerInTheLanguageSwitchedAwayFromNeverReachesTheNewCard() {
        val inJapanese = LookupCard(request("tributary", english, japanese), LookupStatus.Loading)
        val inEnglish = LookupCard(request("tributary", english, english), LookupStatus.Loading)
        val late = LookupStatus.Answer(listOf(AnswerSection.Translation(emptyList())), done = true)
        val first = LookupStack.of(inJapanese)
        val switched = first.back()?.push(inEnglish) ?: LookupStack.of(inEnglish)
        assertSame(switched, switched.withStatus(inJapanese.request, late))
        val deeper = LookupStack.of(root).push(inJapanese)
        val switchedDeeper = deeper.back()?.push(inEnglish) ?: LookupStack.of(inEnglish)
        assertEquals(listOf("cascade", "tributary"), switchedDeeper.trail)
        assertSame(switchedDeeper, switchedDeeper.withStatus(inJapanese.request, late))
        assertEquals(LookupStatus.Loading, switchedDeeper.top.status)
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

    @Test
    fun askingShowsAnEmptyExplanationUnderTheEntry() {
        val request = request("run")
        val entry = AnswerSection.Dictionary("English (Wiktionary)", listOf(AnswerLine(null, "run", english)), "CC")
        val loading = LookupStack.of(LookupCard(request, LookupStatus.Loading))
        assertEquals(
            LookupStatus.Answer(listOf(AnswerSection.Explanation(LookupSource.GeminiNano, emptyList())), done = false),
            loading.asking(request, LookupSource.GeminiNano).top.status,
        )
        val withEntry = loading.withStatus(request, LookupStatus.Answer(listOf(entry), done = false))
        val asked = withEntry.asking(request, LookupSource.OnDevice("Qwen"))
        assertEquals(
            listOf(entry, AnswerSection.Explanation(LookupSource.OnDevice("Qwen"), emptyList())),
            (asked.top.status as LookupStatus.Answer).sections,
        )
        assertEquals("asked once", asked, asked.asking(request, LookupSource.GeminiNano))
        val done = withEntry.withStatus(request, LookupStatus.Answer(listOf(entry), done = true))
        assertEquals(done, done.asking(request, LookupSource.GeminiNano))
        assertEquals("another card's update", loading, loading.asking(request("walk"), LookupSource.GeminiNano))
    }

    @Test
    fun linesAreNumberedAcrossSections() {
        val request = request("run")
        val entry = AnswerSection.Dictionary("pack", listOf(AnswerLine(null, "run fast", english)), "CC")
        val explanation = AnswerSection.Explanation(
            LookupSource.GeminiNano,
            listOf(AnswerLine("Meaning", "to move quickly", english)),
        )
        val sections = listOf(entry, explanation).sectionsWithWords(breaker)
        val stack = LookupStack.of(LookupCard(request, LookupStatus.Answer(sections, done = true)))
            .select(line = 1, word = 2)
        assertEquals("quickly", stack.selectedText)
        assertEquals("to move quickly", stack.nestedRequest()?.context)
    }

    @Test
    fun theTopCardTakesItsRequestsFormsOnlyWhileItIsStillOnTop() {
        val plain = request("行動", source = japanese, answer = english)
        val detailed = plain.copy(reading = "こうどう")
        val loading = LookupStack.of(LookupCard(plain, LookupStatus.Loading))

        val updated = loading.withRequest(plain, detailed)
        assertEquals(detailed, updated.top.request)
        assertEquals(LookupStatus.Loading, updated.top.status)

        val movedOn = loading.push(LookupCard(request("tributary"), LookupStatus.Loading))
        assertSame(movedOn, movedOn.withRequest(plain, detailed))
    }

    @Test
    fun switchingTheDictionaryChipKeepsTheAnswerAndOutlivesLaterUpdates() {
        val english = LookupLanguage.ENGLISH
        val request = LookupRequest("objective channeling", "context", null, english, english)
        val chips = listOf(DictionaryChip("objective", "objective"), DictionaryChip("channeling", "channeling"))
        val first = AnswerSection.Dictionary("pack", listOf(AnswerLine(null, "objective", english)), "", chips, 0)
        val explanation = AnswerSection.Explanation(
            LookupSource.GeminiNano,
            listOf(AnswerLine("Meaning", "aimed", english)),
        )
        val stack = LookupStack.of(LookupCard(request, LookupStatus.Answer(listOf(first, explanation), done = false)))

        val other = AnswerSection.Dictionary(
            "pack",
            listOf(AnswerLine(null, "channeling", english)),
            "",
            chips,
            1,
            switched = true,
        )
        val switched = stack.withDictionary(request, other)
        assertEquals(listOf(other, explanation), (switched.top.status as LookupStatus.Answer).sections)

        val more = AnswerSection.Explanation(
            LookupSource.GeminiNano,
            explanation.lines + AnswerLine("Nuance", "formal", english),
        )
        val later = switched.withStatus(request, LookupStatus.Answer(listOf(first, more), done = true))
        assertEquals("the chosen chip stays", listOf(other, more), (later.top.status as LookupStatus.Answer).sections)
    }
}
