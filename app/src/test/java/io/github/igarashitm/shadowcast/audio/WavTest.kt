package io.github.igarashitm.shadowcast.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class WavTest {
    @Test
    fun writesHeaderAndLittleEndianSamples() {
        val bytes = Wav.encode(shortArrayOf(1, -2, 300))
        assertEquals(44 + 6, bytes.size)
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(16_000, b.getInt(24))
        assertEquals(6, b.getInt(40))
        assertEquals(1.toShort(), b.getShort(44))
        assertEquals((-2).toShort(), b.getShort(46))
        assertEquals(300.toShort(), b.getShort(48))
    }
}
