package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.debug.RecordingLogger
import io.github.igarashitm.shadowcast.dictionary.BaseWords
import io.github.igarashitm.shadowcast.dictionary.DictionaryEntry
import io.github.igarashitm.shadowcast.dictionary.DictionaryHit
import io.github.igarashitm.shadowcast.dictionary.DictionaryLookup
import io.github.igarashitm.shadowcast.dictionary.DictionaryPack
import io.github.igarashitm.shadowcast.dictionary.DictionaryPacks
import io.github.igarashitm.shadowcast.dictionary.Pronunciation
import io.github.igarashitm.shadowcast.dictionary.Sense
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lookups of inflected words whose own entry names their base word, over rows laid out as en-ja's. */
class BaseWordsLookupTest {
    private fun entry(word: String, pos: String, vararg glosses: String, source: String = "ja.wiktionary") =
        DictionaryEntry(word, null, pos, glosses.map { Sense(it) }, source = source)

    private val rows = listOf(
        entry("brought", "verb", "bringの過去・過去分詞形。"),
        DictionaryEntry(
            "bring",
            null,
            "verb",
            listOf(Sense("持ってくる。"), Sense("連れてくる。")),
            listOf(Pronunciation("/bɹɪŋ/")),
            source = "ja.wiktionary",
        ),
        entry("home", "noun", "家。"),
        entry("children", "noun", "childの複数形。"),
        entry("child", "noun", "子供。", source = "jmdict"),
        entry("leaves", "verb", "leaveの直説法現在第三人称単数形。"),
        entry("leaves", "noun", "leafの複数形。"),
        entry("leave", "noun", "許可。"),
        entry("leave", "verb", "残す。"),
        entry("leaf", "noun", "葉。"),
        entry("went", "verb", "goの過去形。", "（古語）wendの過去形。"),
        entry("go", "verb", "行く。"),
        entry("saw", "noun", "鋸。"),
        entry("saw", "verb", "鋸で切る。"),
        entry("saw", "verb", "seeの過去形。"),
        entry("see", "verb", *Array(20) { "見る$it。" }, source = "jmdict"),
        entry("felt", "noun", "フェルト。"),
        entry("felt", "verb", "feelの過去形・過去分詞。"),
        entry("feel", "verb", "感じる。"),
        entry("better", "adj", "goodの比較級。", "wellの比較級。"),
        entry("better", "verb", "～を改良する。"),
        entry("good", "adj", "良い。"),
        entry("well", "adv", "上手に。"),
        entry("bettor", "noun", "賭ける人。"),
        entry("worse", "adj", "（badの比較級）より悪い。より劣る。", "（illの比較級）（体調が）より悪い。"),
        entry("worse", "adv", "（badlyの比較級）より悪く。"),
        entry("bad", "adj", "悪い。"),
        entry("ill", "adj", "病気の。"),
        entry("badly", "adv", "悪く。"),
        entry("data", "noun", "データ。"),
        entry("datum", "noun", "資料。"),
        entry("alpha", "verb", "betaの過去形。"),
        entry("beta", "verb", "alphaの過去形。"),
    )

    private val pack = object : DictionaryPack {
        private val forms = mapOf(
            "brought" to listOf("bring"),
            "children" to listOf("child", "childer"),
            "leaves" to listOf("leave", "leaf"),
            "went" to listOf("go"),
            "saw" to listOf("saw", "see"),
            "felt" to listOf("feel"),
            "better" to listOf("good", "well", "bettor"),
            "worse" to listOf("bad", "ill", "badly"),
            "data" to listOf("datum"),
            "alpha" to listOf("beta"),
            "beta" to listOf("alpha"),
        )

        override fun meta() = emptyMap<String, String>()
        override fun entries(key: String) = rows.filter { DictionaryPack.key(it.headword) == key }
        override fun lemmas(key: String) = forms[key].orEmpty()
        override fun headwords() = rows.map { it.headword }.distinct()
    }

    private fun hit(word: String): DictionaryHit = requireNotNull(DictionaryLookup.find(pack, word, "en"))

    private fun DictionaryHit.baseWords() = bases.map { it.word }

    private fun result(hit: DictionaryHit) =
        DictionaryResult(hit, LookupLanguage.JAPANESE, DictionaryAnswer.attribution(hit, "pack"), "English → 日本語")

    private class FakeModel(private val answer: String) : LanguageModel {
        val prompts = mutableListOf<String>()

        override suspend fun availability() = LanguageModel.Availability.AVAILABLE
        override suspend fun download(): String? = null
        override fun generate(prompt: String): Flow<String> {
            prompts += prompt
            return flowOf(answer)
        }
    }

    private val translator = object : Translator {
        override suspend fun isReady(source: String, target: String) = true
        override suspend fun download(source: String, target: String) = Unit
        override suspend fun translate(text: String, source: String, target: String) = text
    }

    private fun engine(model: LanguageModel): LookupEngine {
        val log = RecordingLogger()
        return LookupEngine(Explainer(model, ModelGate(), log, clock = { 0L }), translator, log) { request ->
            DictionaryLookup.find(pack, request.expression, request.source.code)?.let(::result)
        }
    }

    private fun request(word: String, context: String) =
        LookupRequest(word, context, null, LookupLanguage.ENGLISH, LookupLanguage.JAPANESE)

    private suspend fun LookupEngine.last(request: LookupRequest, sensePick: SensePickSetting = SensePickSetting.ON) =
        (lookUp(request, sensePick = sensePick).toList().last() as LookupUpdate.Answer).sections

    private suspend fun card(word: String): AnswerSection.Dictionary =
        engine(FakeModel("Sense: 1")).last(request(word, word)).first() as AnswerSection.Dictionary

    private fun AnswerSection.shown() = lines.filter { it.note == null }.map { it.text }

    @Test
    fun formGlossesAreToldFromMeaningsThatMentionTheForm() {
        for (gloss in listOf(
            "bringの過去・過去分詞形。",
            "leave の過去形、過去分詞形。",
            "\"run\" の現在分詞形。",
            "rin の過去形",
            "（古語）wendの過去形。",
            "reside'の直説法現在第三人称単数形。",
            "bear （熊）の複数形",
            "carry'の動名詞又は現在分詞。",
        )) {
            assertTrue(gloss, BaseWords.isFormOnly(gloss))
        }
        for (gloss in listOf(
            "（badの比較級）より悪い。より劣る。",
            "footの複数形。 フィート。",
            "young の比較級。若いほうの。",
            "〔word in plural form〕複数形、複数",
            "temperatureの短縮。",
            "（口語、had betterのhadを略した形）～しなければならない。",
            "鋸。",
        )) {
            assertFalse(gloss, BaseWords.isFormOnly(gloss))
        }
    }

    @Test
    fun aWordThatIsOnlyAFormShowsItsBaseWordsEntryUnderTheLineThatNamesIt() = runTest {
        val brought = card("brought")
        assertEquals(
            listOf("brought · verb", "bringの過去・過去分詞形。", "bring · verb", "持ってくる。", "連れてくる。"),
            brought.shown(),
        )
        assertTrue("with its pronunciation", brought.lines.any { it.note is AnswerNote.Pronunciations })
        assertEquals("no buttons: it's all on the card", emptyList<DictionaryChip>(), brought.chips)
        assertEquals(listOf("children · noun", "childの複数形。", "child · noun", "子供。"), card("children").shown())
        assertEquals(
            "both sources credited",
            DictionaryPacks.WIKTIONARY_ATTRIBUTION + " " + DictionaryPacks.JMDICT_ATTRIBUTION,
            card("children").attribution,
        )
        assertEquals("the obsolete base has no entry", listOf("go"), hit("went").baseWords())
        assertTrue(hit("went").formOnly)
    }

    @Test
    fun twoFormEntriesDontTakeTheBaseWordsPlacesAndTheRightPartOfSpeechComesFirst() = runTest {
        assertEquals(
            listOf("leaves · verb", "leaves · noun", "leave · verb", "leaf · noun"),
            card("leaves").shown().filter { " · " in it },
        )
    }

    @Test
    fun aWordWithItsOwnMeaningsKeepsItsCardAndGetsAButtonPerBaseWord() = runTest {
        val saw = card("saw")
        assertEquals("as before", listOf("saw · noun", "鋸。", "saw · verb", "鋸で切る。"), saw.shown())
        assertEquals(listOf("saw", "see"), saw.chips.map { it.text })
        assertEquals(0, saw.selected)
        assertEquals(listOf("felt", "feel"), card("felt").chips.map { it.text })
        assertEquals(
            "not bettor, which no gloss names",
            listOf("better", "good", "well"),
            card("Better").chips.map {
                it.text
            },
        )
        assertEquals(listOf("worse", "bad", "ill", "badly"), card("worse").chips.map { it.text })
    }

    @Test
    fun aButtonSwitchesToTheBaseWordWithoutTheModel() = runTest {
        val model = FakeModel("Sense: 1")
        val engine = engine(model)
        val saw = request("saw", "I saw him.")
        val chips = (engine.last(saw).first() as AnswerSection.Dictionary).chips
        val asked = model.prompts.size

        val see = requireNotNull(engine.dictionaryCard(saw, chips[1]))
        assertEquals("see · verb", see.shown().first())
        assertEquals("saw · noun", engine.dictionaryCard(saw, chips[0])?.shown()?.first())
        assertEquals(asked, model.prompts.size)
    }

    @Test
    fun wordsWithoutANamedBaseWordStayAsTheyWere() = runTest {
        for (word in listOf("home", "data", "bring")) {
            val hit = hit(word)
            assertEquals(word, emptyList<String>(), hit.baseWords())
            assertEquals(word, emptyList<DictionaryChip>(), card(word).chips)
            assertEquals(word, SensePick.number(hit.entries), SensePick.number(hit))
        }
    }

    @Test
    fun wordsThatAreOnlyFormsOfEachOtherLeadNowhere() {
        assertEquals(emptyList<String>(), hit("alpha").baseWords())
    }

    @Test
    fun theSensesOfferedShareThePlacesAndLeaveOutTheForms() {
        val saw = SensePick.number(hit("saw"))
        assertEquals(SensePick.MAX_SENSES, saw.size)
        assertEquals(List(2) { "saw" } + List(10) { "see" }, saw.map { it.word })
        assertEquals((1..12).toList(), saw.map { it.number })
        assertTrue(saw.none { it.gloss == "seeの過去形。" })
        assertEquals(listOf("bring: 持ってくる。", "bring: 連れてくる。"), SensePick.number(hit("brought")).map { it.text })
        assertEquals(
            "a meaning that mentions its form is offered",
            "worse: （badの比較級）より悪い。より劣る。",
            SensePick.number(hit("worse")).first().text,
        )
        assertEquals(listOf("saw", "saw", "see", "see", "see"), SensePick.number(hit("saw"), 5).map { it.word })
    }

    @Test
    fun theModelCanPickASenseOfTheBaseWord() = runTest {
        val model = FakeModel("Sense: 4\nReason: He was seen.")
        val sections = engine(model).last(request("saw", "I saw him."))

        assertTrue(model.prompts.single(), "4. see: 見る1。" in model.prompts.single())
        val card = sections.first() as AnswerSection.Dictionary
        val picked = sections.last() as AnswerSection.InContext
        assertEquals(listOf("see · verb", "見る1。"), picked.shown())
        assertEquals("numbered as its own card", "2", picked.lines.last().label)
        assertEquals("credited, as the card shows only saw", DictionaryPacks.JMDICT_ATTRIBUTION, picked.attribution)
        assertEquals(DictionaryPacks.WIKTIONARY_ATTRIBUTION, card.attribution)
    }

    @Test
    fun aBaseWordAlreadyOnTheCardIsCreditedOnce() = runTest {
        val sections = engine(FakeModel("Sense: 2")).last(request("brought", "She brought him."))
        assertEquals("", (sections.last() as AnswerSection.InContext).attribution)
        assertEquals(
            DictionaryPacks.WIKTIONARY_ATTRIBUTION,
            (sections.first() as AnswerSection.Dictionary).attribution,
        )
        val felt = engine(FakeModel("Sense: 2")).last(request("felt", "I felt it."))
        assertEquals("another word, the same source", "", (felt.last() as AnswerSection.InContext).attribution)
        assertEquals("feel · verb", felt.last().shown().first())
        assertEquals(listOf("bring · verb", "連れてくる。"), sections.last().shown())
    }

    @Test
    fun anExplanationIsGroundedInTheBaseWordsSensesToo() = runTest {
        val model = FakeModel("Meaning: noticed.")
        engine(model).last(request("saw", "I saw him."), sensePick = SensePickSetting.OFF)
        val prompt = model.prompts.single()
        assertTrue(prompt, "saw: 鋸。" in prompt && "see: 見る0。" in prompt)
        assertFalse(prompt, "seeの過去形" in prompt)
    }

    @Test
    fun aPhraseWithOnlyAWordInTheDictionaryIsExplainedAsAWhole() = runTest {
        for (setting in SensePickSetting.entries) {
            val model = FakeModel("Meaning: a cheerful look back.")
            engine(model).last(request("felt cheerful", "They felt cheerful."), setting)
            val prompt = model.prompts.single()
            assertTrue(prompt, "only for its part \"felt\":" in prompt)
            assertTrue("the base word's senses, named", "feel: 感じる。" in prompt)
            assertTrue(prompt, "what the whole expression \"felt cheerful\" means" in prompt)
            assertFalse(prompt, "Base the meaning on it" in prompt)
        }
    }

    @Test
    fun anEntryForTheWholeSelectionKeepsThePrompt() = runTest {
        val idiom = entry("take the cake", "verb", "一番である。")
        val phrases = object : DictionaryPack by pack {
            override fun entries(key: String) = if (key == "take the cake") listOf(idiom) else emptyList()
            override fun lemmas(key: String) = if (key == "took the cake") listOf("take the cake") else emptyList()
        }
        for (selection in listOf("take the cake", "took the cake")) {
            val model = FakeModel("Meaning: to be the best.")
            val engine = LookupEngine(
                Explainer(model, ModelGate(), RecordingLogger(), clock = { 0L }),
                translator,
                RecordingLogger(),
            ) { request -> DictionaryLookup.find(phrases, request.expression, "en")?.let(::result) }
            val request = request(selection, "Those shoes $selection.")
            engine.last(request, SensePickSetting.OFF)
            val expected = LookupPrompt.build(
                selection,
                request.context,
                senses = listOf("一番である。"),
                withExample = false,
            )
            assertEquals(expected, model.prompts.single())
            assertTrue(expected, "Which sense fits this passage? Base the meaning on it." in expected)
        }
    }

    @Test
    fun aWordChipOfAPhraseFollowsTheSameRule() = runTest {
        val engine = engine(FakeModel("Meaning: came home with."))
        val request = request("brought children", "She brought children home.")
        val card = engine.last(request).first() as AnswerSection.Dictionary
        assertEquals("the phrase's own words", listOf("brought", "children"), card.chips.map { it.text })
        assertTrue("bring · verb" in card.shown())
        val children = requireNotNull(engine.dictionaryCard(request, card.chips[1]))
        assertTrue("child · noun" in children.shown())
    }
}
