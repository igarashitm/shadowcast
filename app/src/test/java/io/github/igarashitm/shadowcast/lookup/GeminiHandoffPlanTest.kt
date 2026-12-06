package io.github.igarashitm.shadowcast.lookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What handing a lookup to Gemini stops and frees (#89). */
class GeminiHandoffPlanTest {
    private val explanation = AnswerSection.Explanation(LookupSource.OnDevice("Qwen"), emptyList())

    @Test
    fun anAnswerStillComingIsStopped() {
        assertTrue(GeminiHandoffPlan.of(LookupStatus.Loading).stopAnswer)
        assertTrue(GeminiHandoffPlan.of(LookupStatus.DownloadingTranslation(LookupLanguage.JAPANESE)).stopAnswer)
        assertTrue(GeminiHandoffPlan.of(LookupStatus.Answer(listOf(explanation), done = false)).stopAnswer)
    }

    @Test
    fun aFinishedOrFailedLookupIsLeftAlone() {
        assertFalse(GeminiHandoffPlan.of(LookupStatus.Answer(listOf(explanation), done = true)).stopAnswer)
        assertFalse(GeminiHandoffPlan.of(LookupStatus.Unavailable(LookupMessage.GeminiOff)).stopAnswer)
        assertFalse(GeminiHandoffPlan.of(LookupStatus.NoEntry("cake", false, emptyList())).stopAnswer)
        assertFalse("Gemini Nano downloads in AICore", GeminiHandoffPlan.of(LookupStatus.DownloadingModel).stopAnswer)
        assertFalse(GeminiHandoffPlan.of(null).stopAnswer)
    }

    @Test
    fun theModelAndAnIdleParakeetAreAlwaysFreed() {
        for (status in listOf(LookupStatus.Loading, LookupStatus.Answer(listOf(explanation), done = true), null)) {
            val plan = GeminiHandoffPlan.of(status)
            assertTrue(plan.releaseOnDeviceModel)
            assertTrue(plan.releaseIdleParakeet)
        }
    }

    @Test
    fun theLogSaysWhatWasStoppedAndUnloaded() {
        val stopping = GeminiHandoffPlan.of(LookupStatus.Loading)
        val finished = GeminiHandoffPlan.of(null)
        assertEquals("Ask Gemini: stopped the Qwen answer and unloaded it", stopping.describe("Qwen"))
        assertEquals("Ask Gemini: stopped the answer; no on-device model was loaded", stopping.describe(null))
        assertEquals("Ask Gemini: unloaded Qwen", finished.describe("Qwen"))
        assertEquals("Ask Gemini: no on-device model to unload", finished.describe(null))
    }
}
