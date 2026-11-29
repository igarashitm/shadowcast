package io.github.igarashitm.shadowcast.audio

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Mp3IndexTest {
    /** One MPEG-1 layer III frame header at 44.1 kHz stereo with [bitrateIndex], padded to its length. */
    private fun frame(bitrateIndex: Int, padding: Boolean = false, tag: String? = null): ByteArray {
        val kbps = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)[bitrateIndex]
        val length = 144 * kbps * 1_000 / 44_100 + if (padding) 1 else 0
        val bytes = ByteArray(length)
        bytes[0] = 0xFF.toByte()
        bytes[1] = 0xFB.toByte()
        bytes[2] = ((bitrateIndex shl 4) or (if (padding) 0x2 else 0)).toByte()
        bytes[3] = 0x00
        tag?.toByteArray()?.copyInto(bytes, 4 + 32)
        return bytes
    }

    private fun id3(size: Int) =
        byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0, 0, 0, 0, size.toByte()) +
            ByteArray(size)

    private fun index(bytes: ByteArray) = Mp3Index.scan({ position, buffer, length ->
        if (position >= bytes.size) {
            -1
        } else {
            val n = minOf(length, bytes.size - position.toInt())
            bytes.copyInto(buffer, 0, position.toInt(), position.toInt() + n)
            n
        }
    }, bytes.size.toLong())

    @Test
    fun aVbrStreamIsIndexedByFrameNotByBitrate() {
        val out = ByteArrayOutputStream()
        out.write(id3(20))
        out.write(frame(9, tag = "Info"))
        val offsets = mutableListOf<Long>()
        for (i in 0 until 200) {
            offsets += out.size().toLong()
            out.write(frame(if (i % 3 == 0) 14 else 5, padding = i % 2 == 0))
        }
        out.write(byteArrayOf(1, 2, 3))
        out.write("TAG".toByteArray() + ByteArray(125))
        val index = requireNotNull(index(out.toByteArray()))

        assertEquals("the Info frame isn't audio", 200, index.frames)
        fun at(frame: Int) = frame * 1_152L * 1_000_000L / 44_100
        val (offset, time) = index.locate(at(100) + 5_000, prerollUs = 0)
        assertEquals(offsets[100], offset)
        assertEquals(at(100), time)
        assertEquals(offsets[96] to at(96), index.locate(at(100) + 5_000))
        assertEquals(offsets[0] to 0L, index.locate(0))
        assertEquals(offsets[199], index.locate(10_000_000_000L).first)

        assertEquals(at(100), index.timeAt(offsets[100]))
        assertEquals(0L, index.timeAt(offsets[0]))
        assertNull("inside a frame", index.timeAt(offsets[100] + 1))
        assertNull("the Info frame", index.timeAt(30))
        assertEquals(at(200), index.durationUs)
    }

    @Test
    fun junkBetweenFramesIsSkipped() {
        val out = ByteArrayOutputStream()
        repeat(10) { out.write(frame(9)) }
        out.write(ByteArray(333) { 0x55 })
        repeat(10) { out.write(frame(9)) }
        assertEquals(20, requireNotNull(index(out.toByteArray())).frames)
    }

    @Test
    fun otherDataHasNoIndex() {
        assertNull(index(ByteArray(10_000) { (it * 7).toByte() }))
        assertNull(index(ByteArray(0)))
    }
}
