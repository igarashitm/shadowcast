package io.github.igarashitm.shadowcast.audio

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test

class Mp3SampleClockTest {
    private val frameUs = 1_152L * 1_000_000L / 44_100

    private fun frame(bitrateIndex: Int): ByteArray {
        val kbps = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)[bitrateIndex]
        val bytes = ByteArray(144 * kbps * 1_000 / 44_100)
        bytes[0] = 0xFF.toByte()
        bytes[1] = 0xFB.toByte()
        bytes[2] = (bitrateIndex shl 4).toByte()
        return bytes
    }

    private val offsets = mutableListOf<Long>()

    private val index: Mp3Index = run {
        val out = ByteArrayOutputStream()
        for (i in 0 until 400) {
            offsets += out.size().toLong()
            out.write(frame(if (i < 200) 5 else 14))
        }
        val bytes = out.toByteArray()
        requireNotNull(
            Mp3Index.scan({ position, buffer, length ->
                if (position >= bytes.size) {
                    -1
                } else {
                    val n = minOf(length, bytes.size - position.toInt())
                    bytes.copyInto(buffer, 0, position.toInt(), position.toInt() + n)
                    n
                }
            }, bytes.size.toLong()),
        )
    }

    private fun at(frame: Int) = frame * 1_152L * 1_000_000L / 44_100

    @Test
    fun aSampleIsDatedByTheFrameAtItsOffset() {
        val clock = Mp3SampleClock(index)
        val guessedUs = at(300) + 2_500_000
        assertEquals(at(300), clock.timeUs(offsets[300], guessedUs))
        assertEquals(at(301), clock.timeUs(offsets[301], guessedUs + frameUs))
    }

    @Test
    fun aSampleTheIndexDoesNotKnowKeepsTheLastCorrection() {
        val clock = Mp3SampleClock(index)
        assertEquals("nothing known yet", 1_234L, clock.timeUs(offsets[10] + 7, 1_234L))
        val guessedUs = at(250) - 900_000
        clock.timeUs(offsets[250], guessedUs)
        assertEquals(at(252), clock.timeUs(offsets[252] + 3, guessedUs + at(252) - at(250)))
    }

    @Test
    fun aLaterSeekIsCorrectedAfresh() {
        val clock = Mp3SampleClock(index)
        clock.timeUs(offsets[300], at(300) + 2_000_000)
        assertEquals(at(50), clock.timeUs(offsets[50], at(50) - 300_000))
        assertEquals(at(51), clock.timeUs(offsets[51] + 1, at(51) - 300_000))
    }
}
