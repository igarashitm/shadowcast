package io.github.igarashitm.shadowcast.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmChoiceTest {
    private val gb = 1024L * 1024 * 1024
    private fun model(id: String, role: LlmModel.Role, vararg languages: String) = LlmModel(
        id, id, "r",
        "0".repeat(
            40,
        ),
        "$id.litertlm", 1,
        "0".repeat(
            64,
        ),
        "Apache-2.0",
        languages = if (languages.isEmpty()) {
            setOf(
                LlmModel.ANY_LANGUAGE,
            )
        } else {
            languages.toSet()
        },
        role = role,
    )

    private val default = model("big", LlmModel.Role.DEFAULT)
    private val light = model("small", LlmModel.Role.LIGHT)
    private val japanese = model("ja-model", LlmModel.Role.LANGUAGE, "ja")
    private val catalogue = listOf(default, light, japanese)

    @Test
    fun theCatalogueOffersOneDefaultAndALightModelForEveryLanguage() {
        val offered = LlmModels.OFFERED
        assertEquals("gemma-4-e2b", offered.single { it.role == LlmModel.Role.DEFAULT }.id)
        assertEquals("qwen3.5-0.8b", offered.single { it.role == LlmModel.Role.LIGHT }.id)
        assertTrue(offered.all { it.supports("ja") && it.supports("en") && it.supports("ko") })
        assertTrue(
            "candidates stay in the benchmark",
            LlmModels.ALL.any {
                it.role == LlmModel.Role.CANDIDATE &&
                    it !in offered
            },
        )
    }

    @Test
    fun memoryThenSpeedDecideTheGeneralModel() {
        assertEquals(LlmChoice.Advice(light, LlmChoice.Reason.LOW_MEMORY), LlmChoice.advise(4 * gb, null, catalogue))
        assertEquals(LlmChoice.Advice(default, LlmChoice.Reason.FITS), LlmChoice.advise(8 * gb, null, catalogue))
        assertEquals(LlmChoice.Advice(light, LlmChoice.Reason.SLOW), LlmChoice.advise(8 * gb, 3.0, catalogue))
        assertEquals(LlmChoice.Advice(default, LlmChoice.Reason.FITS), LlmChoice.advise(8 * gb, 9.0, catalogue))
        assertEquals("the TB336FU (4 GB) gets the light model", "qwen3.5-0.8b", LlmChoice.advise(4 * gb).model.id)
    }

    @Test
    fun aLookupUsesTheLanguagesModelThenTheChosenOne() {
        assertNull(LlmChoice.forLookup("en", "big", emptySet(), catalogue))
        assertEquals(default, LlmChoice.forLookup("en", "big", setOf("big", "small"), catalogue))
        assertEquals(light, LlmChoice.forLookup("en", "small", setOf("big", "small"), catalogue))
        assertEquals(
            "falls back to whatever general model is there",
            light,
            LlmChoice.forLookup("en", "big", setOf("small"), catalogue),
        )
        assertEquals(japanese, LlmChoice.forLookup("ja", "big", setOf("big", "ja-model"), catalogue))
        assertEquals(
            "a language model isn't used for other languages",
            default,
            LlmChoice.forLookup("en", "big", setOf("big", "ja-model"), catalogue),
        )
        assertNull("nor on its own", LlmChoice.forLookup("en", null, setOf("ja-model"), catalogue))
    }

    @Test
    fun theFirstLookupOffersTheGeneralModelAndALanguageOnlySuggestsItsOwn() {
        assertEquals(
            LlmChoice.Offer.FirstUse(light),
            LlmChoice.offer("en", null, light, emptySet(), emptySet(), catalogue),
        )
        assertEquals(
            "the user's choice wins",
            LlmChoice.Offer.FirstUse(default),
            LlmChoice.offer("en", "big", light, emptySet(), emptySet(), catalogue),
        )
        assertNull(LlmChoice.offer("en", null, light, emptySet(), setOf(LlmChoice.FIRST_USE), catalogue))
        assertNull(LlmChoice.offer("en", "big", light, setOf("big"), emptySet(), catalogue))
        assertEquals(
            LlmChoice.Offer.BetterFor(japanese, "ja"),
            LlmChoice.offer("ja", "big", light, setOf("big"), emptySet(), catalogue),
        )
        assertNull(LlmChoice.offer("ja", "big", light, setOf("big"), setOf("ja"), catalogue))
        assertNull(LlmChoice.offer("ja", "big", light, setOf("big", "ja-model"), emptySet(), catalogue))
        assertNull(
            "no language model in today's catalogue",
            LlmChoice.offer("ja", "gemma-4-e2b", light, setOf("gemma-4-e2b"), emptySet()),
        )
    }

    @Test
    fun everyModelTranslatesItsOwnAnswerByDefault() {
        for (model in LlmModels.ALL) {
            assertEquals(model.id, io.github.igarashitm.shadowcast.lookup.AnswerPath.ENGLISH_SELF, model.answerPath)
        }
    }

    @Test
    fun theJapaneseModelIsOfferedUntilItsInstalledOrDeclined() {
        val offer = LlmChoice.offerJapanese(emptySet(), setOf(LlmChoice.FIRST_USE, "en", "ja"))
        assertEquals(LlmChoice.Offer.Japanese(LlmModels.LFM), offer)
        assertNull(LlmChoice.offerJapanese(setOf(LlmModels.LFM.id), emptySet()))
        assertNull(LlmChoice.offerJapanese(emptySet(), setOf(LlmChoice.declineKey(checkNotNull(offer)))))
    }

    /** They need prompts of their own, so they never answer like a general model, even when nothing else is there. */
    @Test
    fun theSpecialModelsNeverStandInForAGeneralOne() {
        for (model in listOf(LlmModels.LFM, LlmModels.CAT)) {
            assertNull(LlmChoice.forLookup("en", model.id, setOf(model.id)))
            assertTrue(model !in LlmModels.OFFERED)
        }
    }
}
