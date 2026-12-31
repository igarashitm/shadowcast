package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.dictionary.DictionaryPackInfo
import io.github.igarashitm.shadowcast.lookup.AnswerLine
import io.github.igarashitm.shadowcast.lookup.AnswerSection
import io.github.igarashitm.shadowcast.lookup.DictionaryChip
import io.github.igarashitm.shadowcast.lookup.LookupCard
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupMessage
import io.github.igarashitm.shadowcast.lookup.LookupRequest
import io.github.igarashitm.shadowcast.lookup.LookupSource
import io.github.igarashitm.shadowcast.lookup.LookupStack
import io.github.igarashitm.shadowcast.lookup.LookupStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The lookup sheet's cards on the JVM: what each answer section shows and what the sheet asks of its owner. */
@RunWith(AndroidJUnit4::class)
class LookupSheetTest {
    @get:Rule
    val compose = createComposeRule()

    private val english = LookupLanguage.ENGLISH
    private val pack = DictionaryPackInfo("en-en", "English Wiktionary", "en", "en", null, 5_000_000, null, "CC BY-SA")
    private val meaning = AnswerLine("Meaning", "very easy", english, words = listOf(0..3, 5..8))
    private val inContext = AnswerLine(null, "simple to do", english, words = listOf(0..5, 7..8, 10..11))
    private val calls = mutableListOf<String>()

    private val actions = LookupSheetActions(
        onLanguage = { calls += "language ${it.code}" },
        onBack = { calls += "back" },
        onBackTo = { calls += "back to $it" },
        onWordLongPress = { line, word -> calls += "press $line $word" },
        onWordDrag = { _, _ -> },
        onLookUpSelection = { calls += "look up" },
        onClearSelection = {},
        onPlayHere = { calls += "play here" },
        onSpeak = {},
        onAcceptOffer = {},
        onDismissOffer = {},
        onDismiss = {},
        onDownloadPack = { calls += "download ${it.id}" },
        onOpenSettings = { calls += "settings" },
    )

    private fun card(
        status: LookupStatus,
        expression: String = "piece of cake",
        limited: LookupMessage? = null,
        missingPack: DictionaryPackInfo? = null,
    ) = LookupCard(
        LookupRequest(expression, "It was a piece of cake.", null, english, english),
        status,
        limited,
        missingPack,
    )

    private fun answer(vararg sections: AnswerSection, done: Boolean = true) =
        LookupStatus.Answer(sections.toList(), done)

    private fun show(
        stack: LookupStack,
        second: LookupLanguage? = null,
        askGemini: ((LookupRequest) -> Unit)? = null,
    ) {
        compose.setContent {
            MaterialTheme { LookupSheet(stack, actions, askGemini = askGemini, secondLanguage = { second }) }
        }
    }

    @Test
    fun asSaidHereTakesNoTapsWhileItLooksForTheWords() {
        var finding by mutableStateOf(true)
        val card = card(answer(AnswerSection.Dictionary("English Wiktionary", listOf(meaning), "CC BY-SA")))
        val stack = LookupStack.of(card.copy(request = card.request.copy(clip = 0L..1_000L)))
        compose.setContent { MaterialTheme { LookupSheet(stack, actions, findingHere = finding) } }
        compose.onNodeWithText("As said here").assertIsNotEnabled().performClick()
        assertEquals(emptyList<String>(), calls)
        finding = false
        compose.onNodeWithText("As said here").assertIsEnabled().performClick()
        assertEquals(listOf("play here"), calls)
    }

    @Test
    fun eachSectionIsACardUnderItsSource() {
        show(
            LookupStack.of(
                card(
                    answer(
                        AnswerSection.Dictionary("English Wiktionary", listOf(meaning), "CC BY-SA"),
                        AnswerSection.Explanation(LookupSource.OnDevice("Qwen"), listOf(inContext)),
                        AnswerSection.Translation(listOf(AnswerLine(null, "とても簡単", LookupLanguage.JAPANESE))),
                    ),
                ),
            ),
        )
        compose.onNodeWithText("“piece of cake”").assertExists()
        compose.onNodeWithText("Dictionary · English Wiktionary").assertExists()
        compose.onNodeWithText("Meaning: very easy").assertExists()
        compose.onNodeWithText("CC BY-SA").assertExists()
        compose.onNodeWithText("In this context · Qwen").assertExists()
        compose.onNodeWithText("Translation · on-device").assertExists()
        compose.onNodeWithText("とても簡単").assertExists()
    }

    @Test
    fun anExplanationWithNothingYetSaysWhoIsAsked() {
        show(
            LookupStack.of(card(answer(AnswerSection.Explanation(LookupSource.GeminiNano, emptyList()), done = false))),
        )
        compose.onNodeWithText("Asking Gemini Nano…").assertExists()
    }

    @Test
    fun theLimitedIndicatorIsOnTheSectionStandingInForGeminiAndOpensSettings() {
        show(
            LookupStack.of(
                card(
                    answer(
                        AnswerSection.Dictionary("English Wiktionary", listOf(meaning), "CC BY-SA"),
                        AnswerSection.Explanation(LookupSource.OnDevice("Qwen"), listOf(inContext)),
                    ),
                    limited = LookupMessage.GeminiOff,
                ),
            ),
        )
        compose.onAllNodesWithText("ⓘ Limited").assertCountEquals(1)
        val explanationCard =
            hasAnyDescendant(hasText("In this context · Qwen")) and
                !hasAnyDescendant(hasText("Dictionary · English Wiktionary"))
        compose.onNode(hasText("ⓘ Limited") and hasAnyAncestor(explanationCard)).assertExists()
        compose.onNodeWithText("ⓘ Limited").performClick()
        compose.onNodeWithText("turned off in Settings", substring = true).assertExists()
        compose.onNodeWithText("Open Settings").performClick()
        assertEquals(listOf("settings"), calls)
    }

    @Test
    fun aMissingDictionaryIsOfferedInPlaceOfNoEntry() {
        show(
            LookupStack.of(
                card(
                    LookupStatus.NoEntry("piece of cake", multiWord = true, translation = emptyList()),
                    limited = LookupMessage.GeminiUnavailable,
                    missingPack = pack,
                ),
            ),
        )
        compose.onNodeWithText("No dictionary entry", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Download").performClick()
        assertEquals(listOf("download en-en"), calls)
    }

    @Test
    fun noEntryForSeveralWordsSuggestsFewer() {
        show(LookupStack.of(card(LookupStatus.NoEntry("piece of cake", multiWord = true, translation = emptyList()))))
        compose.onNodeWithText("No dictionary entry for “piece of cake”. Try fewer words.").assertExists()
    }

    @Test
    fun anUnavailableLookupSaysWhy() {
        show(LookupStack.of(card(LookupStatus.Unavailable(LookupMessage.Failed("model crashed")))))
        compose.onNodeWithText("model crashed", substring = true).assertExists()
    }

    @Test
    fun aFurtherCardGoesBackByArrowOrTrail() {
        val first = card(answer(AnswerSection.Translation(listOf(meaning))))
        show(
            LookupStack.of(first)
                .push(card(answer(AnswerSection.Translation(listOf(inContext))), expression = "easy"))
                .push(card(answer(AnswerSection.Translation(listOf(inContext))), expression = "simple")),
        )
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("piece of cake").performClick()
        assertEquals(listOf("back", "back to 0"), calls)
    }

    @Test
    fun choosingAnotherLanguageAsksAgainButTheSameOneDoesNot() {
        show(LookupStack.of(card(answer(AnswerSection.Translation(listOf(meaning))))))
        compose.onNodeWithText("English").performClick()
        compose.onAllNodesWithText("English")[1].performClick()
        compose.onNodeWithText("English").performClick()
        compose.onNodeWithText(LookupLanguage.JAPANESE.displayName).performClick()
        assertEquals(listOf("language ja"), calls)
    }

    @Test
    fun selectingWordsCountsLinesAcrossSections() {
        show(
            LookupStack.of(
                card(
                    answer(
                        AnswerSection.Dictionary("English Wiktionary", listOf(meaning), "CC BY-SA"),
                        AnswerSection.Explanation(LookupSource.OnDevice("Qwen"), listOf(inContext)),
                    ),
                ),
            ),
        )
        compose.onNodeWithText("simple to do").performTouchInput { longClick(centerLeft + Offset(4f, 0f)) }
        assertTrue(calls.toString(), "press 1 0" in calls)
    }

    @Test
    fun anAnswerStillComingCantBeSelectedFrom() {
        show(
            LookupStack.of(
                card(answer(AnswerSection.Explanation(LookupSource.OnDevice("Qwen"), listOf(inContext)), done = false)),
            ),
        )
        compose.onNodeWithText("simple to do").performTouchInput { longClick(centerLeft + Offset(4f, 0f)) }
        assertTrue(calls.toString(), calls.none { it.startsWith("press") })
    }

    @Test
    fun aSensePickedInContextComesBelowTheDictionary() {
        val japanese = LookupLanguage.JAPANESE
        show(
            LookupStack.of(
                card(
                    answer(
                        AnswerSection.Dictionary("English → 日本語", listOf(meaning), "CC BY-SA"),
                        AnswerSection.InContext(
                            LookupSource.OnDevice("Gemma 4 E2B"),
                            listOf(
                                AnswerLine(null, "piece of cake · noun", english),
                                AnswerLine("2", "〔simple or easy job〕お茶の子", japanese),
                            ),
                        ),
                    ),
                ),
            ),
        )
        compose.onNodeWithText("Meaning in this context · Gemma 4 E2B").assertExists()
        compose.onNodeWithText("2: 〔simple or easy job〕お茶の子").assertExists()
        val dictionary = compose.onNodeWithText("Dictionary · English → 日本語").fetchSemanticsNode().positionInRoot.y
        val pick = compose.onNodeWithText("Meaning in this context · Gemma 4 E2B").fetchSemanticsNode().positionInRoot.y
        assertTrue("the pick below the dictionary", pick > dictionary)
    }

    @Test
    fun theDictionaryChipsSwitchOnlyTheDictionaryCard() {
        val chips =
            listOf(
                DictionaryChip("objective", "objective"),
                DictionaryChip("channeling", "channeling"),
                DictionaryChip("of", "of", hasEntry = false),
            )
        val first = AnswerSection.Dictionary(
            "Wiktionary",
            listOf(AnswerLine(null, "objective · noun", english)),
            "",
            chips,
            0,
        )
        val explanation = AnswerSection.Explanation(LookupSource.GeminiNano, listOf(inContext))
        var stack by mutableStateOf(LookupStack.of(card(answer(first, explanation))))
        val chosen = mutableListOf<Int>()
        compose.setContent {
            MaterialTheme {
                LookupSheet(
                    stack,
                    LookupSheetActions(
                        onLanguage = {},
                        onBack = {},
                        onBackTo = {},
                        onWordLongPress = { _, _ -> },
                        onWordDrag = { _, _ -> },
                        onLookUpSelection = {},
                        onClearSelection = {},
                        onPlayHere = {},
                        onSpeak = {},
                        onAcceptOffer = {},
                        onDismissOffer = {},
                        onDismiss = {},
                        onDictionaryChip = { chosen += it },
                    ),
                )
            }
        }
        compose.onNode(hasText("objective") and isSelectable()).assertIsSelected()
        compose.onNode(hasText("of") and isSelectable()).assertIsNotEnabled()
        compose.onNode(hasText("channeling") and isSelectable()).performClick()
        assertEquals(listOf(1), chosen)

        val other = first.copy(
            lines = listOf(AnswerLine(null, "channeling · noun", english)),
            selected = 1,
            switched = true,
        )
        stack = stack.withDictionary(stack.top.request, other)
        compose.onNodeWithText("channeling · noun").assertExists()
        compose.onNodeWithText("objective · noun").assertDoesNotExist()
        compose.onNode(hasText("channeling") and isSelectable()).assertIsSelected()
        compose.onNodeWithText("simple to do").assertExists()
    }

    @Test
    fun anInflectedWordsCardOffersItsBaseWordAndCreditsASensePickedFromIt() {
        val saw = AnswerSection.Dictionary(
            "English → 日本語",
            listOf(AnswerLine(null, "saw · noun", english)),
            "Card credit",
            listOf(DictionaryChip("saw", "saw"), DictionaryChip("see", "see")),
        )
        val picked = AnswerSection.InContext(
            LookupSource.GeminiNano,
            listOf(AnswerLine(null, "see · verb", english)),
            "Sense credit",
        )
        show(LookupStack.of(card(answer(saw, picked))))
        compose.onNode(hasText("saw") and isSelectable()).assertIsSelected()
        compose.onNode(hasText("see") and isSelectable()).assertExists()
        compose.onNodeWithText("Card credit").assertExists()
        compose.onNodeWithText("Sense credit").assertExists()
    }

    @Test
    fun askGeminiIsOnTheInContextCardAndHandsOverTheCardsRequest() {
        val asked = mutableListOf<LookupRequest>()
        show(
            LookupStack.of(
                card(
                    answer(
                        AnswerSection.Dictionary("English Wiktionary", listOf(meaning), "CC BY-SA"),
                        AnswerSection.Explanation(LookupSource.OnDevice("Qwen"), listOf(inContext)),
                    ),
                ),
            ),
            askGemini = { asked += it },
        )
        val explanationCard =
            hasAnyDescendant(hasText("In this context · Qwen")) and
                !hasAnyDescendant(hasText("Dictionary · English Wiktionary"))
        compose.onNode(hasText("Ask Gemini (test)") and hasAnyAncestor(explanationCard)).performClick()
        assertEquals(listOf("piece of cake"), asked.map { it.expression })
    }

    @Test
    fun withoutAnInContextCardAskGeminiFollowsTheFinishedAnswer() {
        val asked = mutableListOf<LookupRequest>()
        show(
            LookupStack.of(card(answer(AnswerSection.Dictionary("English Wiktionary", listOf(meaning), "CC BY-SA")))),
            askGemini = { asked += it },
        )
        compose.onNodeWithText("Ask Gemini (test)").performClick()
        assertEquals(1, asked.size)
    }

    @Test
    fun theSecondButtonAsksInItsOwnLanguage() {
        val asked = mutableListOf<LookupRequest>()
        show(
            LookupStack.of(card(answer(AnswerSection.Explanation(LookupSource.OnDevice("Qwen"), listOf(inContext))))),
            second = LookupLanguage.of("fr"),
            askGemini = { asked += it },
        )
        compose.onNodeWithText("Ask Gemini in French").performClick()
        compose.onNodeWithText("Ask Gemini (test)").performClick()
        assertEquals(listOf("fr", "en"), asked.map { it.answer.code })
    }

    @Test
    fun askGeminiWaitsForTheAnswer() {
        show(LookupStack.of(card(LookupStatus.Loading)), askGemini = {})
        compose.onNodeWithText("Ask Gemini (test)").assertDoesNotExist()
    }

    @Test
    fun askGeminiIsHiddenWhereNotOffered() {
        show(LookupStack.of(card(answer(AnswerSection.Explanation(LookupSource.OnDevice("Qwen"), listOf(inContext))))))
        compose.onNodeWithText("In this context · Qwen").assertExists()
        compose.onNodeWithText("Ask Gemini (test)").assertDoesNotExist()
    }

    @Test
    fun withNoEntryAskGeminiIsStillOffered() {
        val asked = mutableListOf<LookupRequest>()
        show(
            LookupStack.of(card(LookupStatus.NoEntry("piece of cake", multiWord = true, translation = emptyList()))),
            askGemini = { asked += it },
        )
        compose.onNodeWithText("Ask Gemini (test)").performClick()
        assertEquals(listOf("piece of cake"), asked.map { it.expression })
    }

    @Test
    fun whenTheLookupIsUnavailableAskGeminiIsStillOffered() {
        val asked = mutableListOf<LookupRequest>()
        show(LookupStack.of(card(LookupStatus.Unavailable(LookupMessage.GeminiOff))), askGemini = { asked += it })
        compose.onNodeWithText("Ask Gemini (test)").performClick()
        assertEquals(1, asked.size)
    }

    @Test
    fun whenGeminiNanoIsNotRespondingTheCardSaysSoAndKeepsTheEntryAndAskGemini() {
        val asked = mutableListOf<LookupRequest>()
        show(
            LookupStack.of(
                card(
                    answer(AnswerSection.Dictionary("English Wiktionary", listOf(meaning), "CC BY-SA")),
                    limited = LookupMessage.GeminiNotResponding,
                ),
            ),
            askGemini = { asked += it },
        )
        compose.onNodeWithText("Gemini Nano isn't responding. Restarting the phone may fix it.").assertExists()
        compose.onNodeWithText("Dictionary · English Wiktionary").assertExists()
        compose.onNodeWithText("Ask Gemini (test)").performClick()
        assertEquals(1, asked.size)
        compose.onNodeWithText("ⓘ Limited").performClick()
        compose.onNodeWithText("so lookups use the dictionary", substring = true).assertExists()
    }

    @Test
    fun withoutAnEntryAFailedModelIsStillExplainedAboveAskGemini() {
        show(
            LookupStack.of(
                card(
                    LookupStatus.NoEntry("piece of cake", multiWord = true, translation = emptyList()),
                    limited = LookupMessage.OnDeviceModelFailed,
                ),
            ),
            askGemini = {},
        )
        compose.onNodeWithText("The on-device model couldn't answer.", substring = true).assertExists()
        compose.onNodeWithText("Ask Gemini (test)").assertExists()
    }

    @Test
    fun anUnfinishedAnswerWithoutAnInContextCardWaitsBeforeOfferingAskGemini() {
        show(
            LookupStack.of(
                card(answer(AnswerSection.Dictionary("English Wiktionary", listOf(meaning), "CC BY-SA"), done = false)),
            ),
            askGemini = {},
        )
        compose.onNodeWithText("Ask Gemini (test)").assertDoesNotExist()
    }

    @Test
    fun aCardHandedToGeminiSaysSoWithoutAskingAgain() {
        show(LookupStack.of(card(LookupStatus.Loading)).handOff())
        compose.onNodeWithText("Asked Gemini instead.").assertExists()
        compose.onNodeWithText("Looking up…", substring = true).assertDoesNotExist()
        compose.onNodeWithText("In this context").assertExists()
    }

    private val cat = LookupSource.OnDevice("CAT-Translate 0.8B")
    private val translated = listOf(AnswerLine(null, "テストは簡単だった。", LookupLanguage.JAPANESE))

    @Test
    fun aSentenceBeingTranslatedSaysSoUnderTheEntry() {
        val entry = AnswerSection.Dictionary("English Wiktionary", listOf(meaning), "CC BY-SA")
        show(LookupStack.of(card(answer(entry, AnswerSection.Sentence(cat, emptyList()), done = false))), askGemini = {
        })
        compose.onNodeWithText("very easy", substring = true).assertExists()
        compose.onNodeWithText("Translating the sentence…").assertExists()
        compose.onNodeWithText("Ask Gemini (test)").assertExists()
    }

    @Test
    fun aTranslatedSentenceIsLabelledWithItsModel() {
        show(LookupStack.of(card(LookupStatus.NoEntry("piece of cake", true, translated, cat))))
        compose.onNodeWithText("Sentence translation · CAT-Translate 0.8B").assertExists()
        compose.onNodeWithText("Translating the sentence…").assertDoesNotExist()
    }
}
