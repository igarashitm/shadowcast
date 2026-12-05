package io.github.igarashitm.shadowcast.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackSpeedsTest {
    @Test
    fun theSpeedButtonGoesToTheNextSpeedAndWrapsAround() {
        assertEquals(0.85f, PlaybackSpeeds.next(0.75f))
        assertEquals(1.0f, PlaybackSpeeds.next(0.85f))
        assertEquals(0.75f, PlaybackSpeeds.next(1.0f))
        assertEquals("a speed set elsewhere", 0.75f, PlaybackSpeeds.next(1.5f))
    }
}
