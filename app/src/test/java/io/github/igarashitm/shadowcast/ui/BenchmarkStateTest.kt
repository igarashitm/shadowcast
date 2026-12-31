package io.github.igarashitm.shadowcast.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BenchmarkStateTest {
    @Test
    fun aNewRunLeavesNothingOfTheOldOne() {
        val state = BenchmarkState(
            minutes = 20,
            report = "first 5 min",
            draftEngines = listOf("ML Kit Basic"),
        ).started("20 min from 10:00")
        assertNull(state.report)
        assertEquals(emptyList<String>(), state.draftEngines)
        assertEquals("20 min from 10:00", state.running)
        assertEquals("the settings stay", 20, state.minutes)
    }
}
