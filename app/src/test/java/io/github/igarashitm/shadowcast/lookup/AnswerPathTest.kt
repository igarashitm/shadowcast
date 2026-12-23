package io.github.igarashitm.shadowcast.lookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnswerPathTest {
    @Test
    fun geminiNanoGoesThroughMlKitUnlessSetOtherwise() {
        assertEquals(AnswerPath.ENGLISH_ML_KIT, AnswerPath.forGemini(""))
        assertEquals(AnswerPath.ENGLISH_ML_KIT, AnswerPath.forGemini("SIDEWAYS"))
        assertEquals(AnswerPath.ENGLISH_SELF, AnswerPath.forGemini("ENGLISH_SELF"))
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
