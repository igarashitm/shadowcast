package io.github.igarashitm.shadowcast.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Minimal WAV (RIFF, PCM 16-bit) writer. */
object Wav {
    fun encode(
        samples: ShortArray,
        sampleRate: Int = LinearResampler.TARGET_SAMPLE_RATE,
        channels: Int = 1,
    ): ByteArray {
        val dataSize = samples.size * 2
        val buf = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16) // fmt chunk size
        buf.putShort(1) // PCM
        buf.putShort(channels.toShort())
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * channels * 2) // byte rate
        buf.putShort((channels * 2).toShort()) // block align
        buf.putShort(16) // bits per sample
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataSize)
        buf.asShortBuffer().put(samples)
        return buf.array()
    }
}
