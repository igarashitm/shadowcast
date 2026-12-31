package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.debug.RecordingLogger
import io.github.igarashitm.shadowcast.dictionary.DictionaryEntry
import io.github.igarashitm.shadowcast.dictionary.DictionaryLookup
import io.github.igarashitm.shadowcast.dictionary.DictionaryPack
import io.github.igarashitm.shadowcast.dictionary.Sense
import io.github.igarashitm.shadowcast.language.JapaneseWords
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The first 📖 card of a selection: its entry is the highlighted chip's, over two packs tried in order. */
class DictionaryCardTest {
    private class Pack(vararg words: String, private val forms: Map<String, String> = emptyMap()) : DictionaryPack {
        private val words = words.toList()

        override fun meta() = emptyMap<String, String>()
        override fun entries(key: String) =
            words.filter { it == key }.map { DictionaryEntry(it, null, null, listOf(Sense("gloss of $it"))) }

        override fun lemmas(key: String) = listOfNotNull(forms[key])
        override fun headwords() = words
    }

    private class FakeModel : LanguageModel {
        val prompts = mutableListOf<String>()

        override suspend fun availability() = LanguageModel.Availability.AVAILABLE
        override suspend fun download(): String? = null
        override fun generate(prompt: String): Flow<String> {
            prompts += prompt
            return flowOf("Meaning: something.")
        }
    }

    private val translator = object : Translator {
        override suspend fun isReady(source: String, target: String) = true
        override suspend fun download(source: String, target: String) = Unit
        override suspend fun translate(text: String, source: String, target: String) = "[$target] $text"
    }

    private val model = FakeModel()

    /** Like the app's store: [bilingual] first, then [own], in the expression's language. */
    private fun engine(bilingual: Pack, own: Pack) = LookupEngine(
        Explainer(model, ModelGate(), RecordingLogger(), clock = { 0L }),
        translator,
        RecordingLogger(),
    ) { request ->
        val packs = listOf(bilingual to request.answer, own to request.source)
        DictionaryLookup.findIn(packs, request.expression, request.source.code, request.forms) { it.first }
            ?.let { (pack, hit) -> DictionaryResult(hit, pack.second, "credit") }
    }

    private fun request(text: String, source: LookupLanguage = LookupLanguage.ENGLISH) = LookupRequest(
        text,
        "$text.",
        null,
        source,
        if (source == LookupLanguage.ENGLISH) LookupLanguage.JAPANESE else LookupLanguage.ENGLISH,
        forms = if (source == LookupLanguage.JAPANESE) JapaneseWords.words(text).flatMap { it.forms } else emptyList(),
    )

    /** Checks the first card shows [shown] with its chip among [chips] highlighted, and the prompt agrees. */
    private suspend fun check(engine: LookupEngine, request: LookupRequest, chips: List<String>, shown: String) {
        val answer = engine.lookUp(request).toList().last() as LookupUpdate.Answer
        val card = answer.sections.first() as AnswerSection.Dictionary
        assertEquals(chips, card.chips.map { it.text })
        assertEquals(shown, card.chips[card.selected].text)
        assertEquals(shown, card.lines.first().text)
        assertEquals("as tapping it", engine.dictionaryCard(request, card.chips[card.selected])?.lines, card.lines)
        val prompt = model.prompts.last()
        assertTrue(prompt, "only for its part \"$shown\":\n1. gloss of $shown\n" in prompt)
        assertTrue(prompt, "what the whole expression \"${request.expression}\" means" in prompt)
    }

    @Test
    fun aFirstWordOnlyTheSecondPackHas() = runTest {
        val engine = engine(Pack("harbor", "boats", "of"), Pack("jolly", "harbor"))
        check(engine, request("jolly harbor of boats"), listOf("jolly", "harbor", "boats"), "jolly")
    }

    @Test
    fun aLaterNounWithItsArticleIsNotAPhrase() = runTest {
        val engine = engine(Pack("admire", "the harbor", "harbor"), Pack())
        check(engine, request("admire the harbor that sleeps"), listOf("admire", "the harbor", "sleeps"), "admire")
    }

    @Test
    fun aPhraseAfterTheFirstWord() = runTest {
        val engine = engine(Pack("gladly", "pick", "pick up", "phones"), Pack())
        check(engine, request("gladly pick up the phones"), listOf("gladly", "pick up", "phones"), "pick up")
    }

    @Test
    fun aFirstWordWithoutAnEntry() = runTest {
        val engine = engine(Pack("boats"), Pack("harbor"))
        check(engine, request("zorple harbor boats"), listOf("zorple", "harbor", "boats"), "harbor")
    }

    private val idioms = Pack("get the hang of", "on the fence", forms = mapOf("got the hang of" to "get the hang of"))

    @Test
    fun anIdiomOnlyTheSecondPackHasComesBeforeItsWordInTheFirst() = runTest {
        val engine = engine(Pack("get", "got", "hang", "fence"), idioms)
        for ((selection, idiom) in listOf(
            "on the fence" to "on the fence",
            "get the hang of" to "get the hang of",
            "got the hang of" to "get the hang of",
        )) {
            val card = sections(engine, selection).first() as AnswerSection.Dictionary
            assertEquals(idiom, card.lines.first().text)
            assertEquals("translated", "[ja] gloss of $idiom", card.lines[1].text)
            assertTrue(card.chips.isEmpty())
            val prompt = model.prompts.last()
            assertTrue(prompt, "1. gloss of $idiom\nWhich sense fits" in prompt)
        }
    }

    @Test
    fun anIdiomBothPacksHaveComesFromTheFirst() = runTest {
        val card = sections(engine(Pack("on the fence", "fence"), idioms), "on the fence").first()
        assertEquals("not translated", "gloss of on the fence", (card as AnswerSection.Dictionary).lines[1].text)
    }

    @Test
    fun anIdiomOnlyTheSecondPackHasGetsItsChipInALongerSelection() = runTest {
        val engine = engine(Pack("sailors", "got", "hang", "knots"), idioms)
        val request = request("sailors got the hang of knots")
        val card = (engine.lookUp(request).toList().last() as LookupUpdate.Answer).sections.first()
        val chips = (card as AnswerSection.Dictionary).chips
        assertEquals(listOf("sailors", "got the hang of", "knots"), chips.map { it.text })
        assertEquals(1, card.selected)
        assertEquals("get the hang of", card.lines.first().text)
        assertTrue("only for its part \"got the hang of\"" in model.prompts.last())
    }

    @Test
    fun aJapaneseFirstWordOnlyTheSecondPackHas() = runTest {
        val engine = engine(Pack("船"), Pack("港"))
        check(engine, request("港と船", LookupLanguage.JAPANESE), listOf("港", "船"), "港")
    }

    @Test
    fun aJapaneseWordWithASuffixKeepsItsFirstPartsEntry() = runTest {
        val engine = engine(Pack("食べる", "経済", "船"), Pack())
        for ((text, shown) in listOf("食べられる" to "食べる", "経済的" to "経済", "経済的な船" to "経済")) {
            val answer = engine.lookUp(request(text, LookupLanguage.JAPANESE)).toList().last() as LookupUpdate.Answer
            val card = answer.sections.first() as? AnswerSection.Dictionary
            assertEquals(text, shown, card?.lines?.first()?.text)
            assertTrue(text, card?.chips.orEmpty().all { it.hasEntry })
        }
    }

    private suspend fun sections(engine: LookupEngine, text: String) =
        (engine.lookUp(request(text)).toList().last() as LookupUpdate.Answer).sections

    @Test
    fun aSingleContentWordIsShownWithoutChips() = runTest {
        val card = sections(engine(Pack("of", "harbor"), Pack()), "of the harbor").first() as AnswerSection.Dictionary
        assertEquals("harbor", card.lines.first().text)
        assertTrue(card.chips.isEmpty())
    }

    @Test
    fun aPrepositionAloneShowsItsEntryButNeverStandsForOtherWords() = runTest {
        val engine = engine(Pack("of"), Pack())
        assertEquals("of", (sections(engine, "of").first() as AnswerSection.Dictionary).lines.first().text)
        assertFalse(sections(engine, "zorple of blargs").any { it is AnswerSection.Dictionary })
    }

    @Test
    fun anIdiomWithAPrepositionStillCoversTheSelection() = runTest {
        val card = sections(engine(Pack("piece of cake", "piece"), Pack()), "piece of cake").first()
        assertEquals("piece of cake", (card as AnswerSection.Dictionary).lines.first().text)
        assertTrue(card.chips.isEmpty())
    }
}
