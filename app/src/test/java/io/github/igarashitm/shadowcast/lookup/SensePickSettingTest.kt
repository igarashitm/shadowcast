package io.github.igarashitm.shadowcast.lookup

import org.junit.Assert.assertEquals
import org.junit.Test

class SensePickSettingTest {
    @Test
    fun onlyTheDefaultDependsOnTheModel() {
        fun picks(value: String) = listOf(true, false).map { SensePickSetting.of(value).picks(gemini = it) }
        assertEquals("Gemini Nano explains, others pick", listOf(false, true), picks(""))
        assertEquals("unknown", listOf(false, true), picks("SIDEWAYS"))
        assertEquals(listOf(true, true), picks("ON"))
        assertEquals(listOf(false, false), picks("OFF"))
    }
}
