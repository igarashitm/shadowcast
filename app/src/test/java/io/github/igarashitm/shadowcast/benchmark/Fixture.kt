package io.github.igarashitm.shadowcast.benchmark

import org.junit.Assume.assumeTrue
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The synthetic test podcast from scripts/test-podcast, loaded from test resources. */
object Fixture {
    private const val DIR = "test-podcast"

    /** Skips the calling test (rather than failing) until the fixture has been generated and committed. */
    fun assumePresent() {
        assumeTrue(
            "Test podcast not generated yet; see scripts/test-podcast/README.md",
            resource(GroundTruth.AUDIO_ASSET) != null && resource(GroundTruth.TRUTH_ASSET) != null,
        )
    }

    val truth: GroundTruth by lazy {
        GroundTruth.parse(requireNotNull(resource(GroundTruth.TRUTH_ASSET)).readText())
    }

    /** 16 kHz mono 16-bit samples. */
    val samples: ShortArray by lazy { readWav(requireNotNull(resource(GroundTruth.AUDIO_ASSET)).readBytes()) }

    private fun resource(name: String) = javaClass.classLoader?.getResource("$DIR/$name")

    private fun readWav(bytes: ByteArray): ShortArray {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF") { "Not a WAV file" }
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = buf.getInt(pos + 4)
            if (id == "fmt ") {
                require(buf.getShort(pos + 10).toInt() == 1) { "Expected mono" }
                require(buf.getInt(pos + 12) == 16_000) { "Expected 16 kHz" }
            }
            if (id == "data") {
                val shorts = ShortArray(size / 2)
                buf.position(pos + 8)
                buf.asShortBuffer().get(shorts)
                return shorts
            }
            pos += 8 + size + (size and 1)
        }
        error("No data chunk")
    }
}
