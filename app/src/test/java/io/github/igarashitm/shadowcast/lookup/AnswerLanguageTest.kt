package io.github.igarashitm.shadowcast.lookup

import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AnswerLanguageTest {
    private val japanese = LookupLanguage.JAPANESE
    private fun language(code: String) = LookupLanguage.ALL.first { it.code == code }

    @Test
    fun japaneseNeedsKanaSoChineseAndEnglishDontPass() = runTest {
        val check = AnswerLanguage()

        assertEquals(AnswerLanguage.Verdict(true, "ja"), check.check("とても簡単なこと。", japanese))
        assertEquals(AnswerLanguage.Verdict(true, "ja"), check.check("朝飯前のこと", japanese))
        assertEquals("Chinese has no kana", AnswerLanguage.Verdict(false, "zh"), check.check("非常容易的事情。", japanese))
        assertEquals(AnswerLanguage.Verdict(false, "ko"), check.check("아주 쉬운 일", japanese))
        assertEquals(
            "unknown without an identifier",
            AnswerLanguage.Verdict(false, null),
            check.check("very easy", japanese),
        )
    }

    @Test
    fun koreanAndChineseAreToldByTheirScripts() = runTest {
        val check = AnswerLanguage()

        assertEquals(AnswerLanguage.Verdict(true, "ko"), check.check("아주 쉬운 일", language("ko")))
        assertEquals(AnswerLanguage.Verdict(true, "zh"), check.check("非常容易的事情", language("zh")))
        assertEquals("kana means Japanese", AnswerLanguage.Verdict(false, "ja"), check.check("簡単なこと", language("zh")))
    }

    @Test
    fun latinLanguagesGoToTheIdentifier() = runTest {
        val check = AnswerLanguage { listOf("en" to 0.3f, "fr-FR" to 0.8f) }

        assertEquals(AnswerLanguage.Verdict(true, "fr"), check.check("une chose facile", language("fr")))
        assertEquals(AnswerLanguage.Verdict(false, "fr"), check.check("une chose facile", language("de")))
        assertEquals(
            "a wrong script is caught before asking",
            AnswerLanguage.Verdict(false, "ja"),
            check.check("簡単なこと", language("de")),
        )
    }

    @Test
    fun whenNothingCanTellTheAnswerIsTakenAsAsked() = runTest {
        assertEquals(AnswerLanguage.Verdict(true, null), AnswerLanguage().check("une chose facile", language("fr")))
        assertEquals(
            AnswerLanguage.Verdict(true, null),
            AnswerLanguage { listOf("und" to 1f) }.check("???", language("fr")),
        )
        assertEquals(
            "an identifier that fails",
            AnswerLanguage.Verdict(true, null),
            AnswerLanguage { throw IOException("no model") }.check("une chose", language("fr")),
        )
    }
}
