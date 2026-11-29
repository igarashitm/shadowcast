package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.language.JapaneseWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseNameCorrectorTest {
    private val names = JapaneseNameCorrector.namesIn(
        listOf("今回のゲストは宮川大介さんです。株式会社サイボウズの青野慶久社長にも伺いました。", "第12回"),
    )
    private val corrector = JapaneseNameCorrector(names)

    private fun segment(text: String) = TranscriptSegment(
        0,
        0,
        5_000,
        JapaneseWords.split(text).mapIndexed { i, w -> TranscriptWord(i, w, i * 300L, 0) },
    )

    private fun corrected(text: String): Pair<String, List<NameCorrector.Change>> {
        val (fixed, changes) = corrector.correct(segment(text))
        assertEquals("words stay 1:1", segment(text).words.size, fixed.words.size)
        return fixed.words.joinToString("") { it.text } to changes
    }

    @Test
    fun namesAreProperNounsAndKatakanaWordsWithReadings() {
        val surfaces = names.map { it.surface }
        assertTrue(surfaces.toString(), "宮川大介" in surfaces && "宮川" in surfaces && "大介" in surfaces)
        assertTrue(surfaces.toString(), "サイボウズ" in surfaces && "青野" in surfaces)
        assertEquals("みやがわ", names.first { it.surface == "宮川" }.reading)
        assertTrue("no common words or numbers: $surfaces", surfaces.none { it in setOf("ゲスト", "株式会社", "社長", "12") })
    }

    @Test
    fun aNameHeardInOtherKanjiKatakanaOrHiraganaIsWrittenAsInTheNotes() {
        assertEquals("宮川さんが話します", corrected("宮側さんが話します").first)
        assertEquals("宮川さんが話します", corrected("ミヤガワさんが話します").first)
        assertEquals("宮川さんが話します", corrected("みやがわさんが話します").first)
        val (text, changes) = corrected("ミヤガワさんが話します")
        assertEquals("宮川さんが話します", text)
        assertEquals(listOf(NameCorrector.Change("ミヤガワ", "宮川")), changes)
    }

    @Test
    fun ordinaryTextIsLeftAlone() {
        for (text in listOf("宮川さんが話します", "そのなかのひとつです", "みやげを買いました", "12回目の放送です", "今日は雨です")) {
            val (fixed, changes) = corrected(text)
            assertEquals(text, fixed)
            assertTrue(changes.toString(), changes.isEmpty())
        }
        val nakano = JapaneseNameCorrector(JapaneseNameCorrector.namesIn(listOf("中野さん")))
        val (fixed, changes) = nakano.correct(segment("そのなかのひとつ"))
        assertEquals("そのなかのひとつ", fixed.words.joinToString("") { it.text })
        assertTrue(changes.isEmpty())
        assertEquals("中野さんと会う", nakano.correct(segment("なかのさんと会う")).first.words.joinToString("") { it.text })
    }

    @Test
    fun theNameIsSpreadOverTheWordsItCovers() {
        val words =
            listOf(TranscriptWord(0, "宮", 0, 0), TranscriptWord(1, "側さん", 300, 0), TranscriptWord(2, "が", 600, 0))
        val out = JapaneseNameCorrector.replace(words, 0..1, "宮川")
        assertEquals(listOf("宮", "川さん", "が"), out?.map { it.text })
        assertEquals(listOf(0L, 300L, 600L), out?.map { it.startMs })
        assertEquals(null, JapaneseNameCorrector.replace(words, 0..4, "宮"))
        val hiragana =
            listOf(TranscriptWord(0, "みや", 0, 0), TranscriptWord(1, "が", 300, 0), TranscriptWord(2, "わさん", 600, 0))
        assertEquals(
            "a partly covered word keeps its own text",
            listOf("宮", "川", "さん"),
            JapaneseNameCorrector.replace(
                hiragana,
                0..3,
                "宮川",
            )?.map { it.text },
        )
    }

    @Test
    fun voicingDoesNotMatterButOtherSoundsDo() {
        assertEquals("みやかわ", io.github.igarashitm.shadowcast.language.JapaneseSound.unvoiced("みやがわ"))
        assertEquals("宮川さんです", corrected("宮側さんです").first)
        assertEquals("宮田さんです", corrected("宮田さんです").first)
    }

    @Test
    fun eachLanguageGetsItsOwnMatcher() {
        val texts = listOf("今回のゲストは宮川大介さんです。")
        val japanese = NameFixers.namesIn(texts, "ja")
        assertTrue(japanese.toString(), "宮川" in japanese)
        val fixer = NameFixers.create(japanese, "ja") { emptySet() }
        assertTrue(fixer is JapaneseNameCorrector)
        assertEquals("宮川さんです", fixer?.correct(segment("ミヤガワさんです"))?.first?.words?.joinToString("") { it.text })
        assertTrue(
            NameFixers.create(NameFixers.namesIn(listOf("Meet Baldwin Hardware today."), "en"), "en") {
                emptySet()
            } is NameCorrector,
        )
        assertEquals(emptyList<String>(), NameFixers.namesIn(texts, "ko"))
        assertEquals(null, NameFixers.create(listOf("Seoul"), "ko") { emptySet() })
        assertEquals(null, NameFixers.create(emptyList(), "ja") { emptySet() })
    }
}
