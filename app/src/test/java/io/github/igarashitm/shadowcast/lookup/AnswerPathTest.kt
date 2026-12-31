package io.github.igarashitm.shadowcast.lookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnswerPathTest {
    @Test
    fun geminiNanoAnswersInJapaneseItselfAndOtherLanguagesGoThroughMlKit() {
        for (language in LookupLanguage.ALL) {
            val expected = if (language.code == "ja") AnswerPath.DIRECT else AnswerPath.ENGLISH_ML_KIT
            assertEquals(language.code, expected, AnswerPath.forGemini("", language))
            assertEquals("unknown setting", expected, AnswerPath.forGemini("SIDEWAYS", language))
        }
    }

    @Test
    fun theDebugSettingOverridesGeminiNanosDefault() {
        for (path in AnswerPath.entries) {
            assertEquals(path, AnswerPath.forGemini(path.name, LookupLanguage.JAPANESE))
            assertEquals(path, AnswerPath.forGemini(path.name, LookupLanguage.ALL.first { it.code == "ko" }))
        }
    }

    @Test
    fun theDebugSettingOverridesEveryModelsOwnPath() {
        for (own in AnswerPath.entries) {
            assertEquals(own, AnswerPath.effective(own, AnswerPath.fromSetting("")))
            assertEquals(AnswerPath.ENGLISH_SELF, AnswerPath.effective(own, AnswerPath.fromSetting("ENGLISH_SELF")))
        }
    }

    @Test
    fun anUnknownSettingMeansTheModelsOwn() {
        assertNull(AnswerPath.fromSetting("SIDEWAYS"))
        assertEquals(AnswerPath.DIRECT, AnswerPath.effective(AnswerPath.DIRECT, AnswerPath.fromSetting("SIDEWAYS")))
    }
}
