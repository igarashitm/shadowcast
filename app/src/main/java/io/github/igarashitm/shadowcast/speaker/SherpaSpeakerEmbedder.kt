package io.github.igarashitm.shadowcast.speaker

import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import java.io.File

/** [SpeakerEmbedder] running a sherpa-onnx speaker embedding model from a file, on the CPU. */
class SherpaSpeakerEmbedder(model: File) : SpeakerEmbedder {
    private val extractor = SpeakerEmbeddingExtractor(
        config = SpeakerEmbeddingExtractorConfig(model = model.path, numThreads = 2),
    )

    override fun embed(samples: ShortArray): FloatArray? {
        val stream = extractor.createStream()
        try {
            stream.acceptWaveform(FloatArray(samples.size) { samples[it] / 32_768f }, SAMPLE_RATE)
            stream.inputFinished()
            return if (extractor.isReady(stream)) extractor.compute(stream) else null
        } finally {
            stream.release()
        }
    }

    override fun close() = extractor.release()

    companion object {
        private const val SAMPLE_RATE = 16_000

        /** Loads [model] and embeds a second of tone, throwing if that doesn't give an embedding. */
        fun validate(model: File) {
            SherpaSpeakerEmbedder(model).use { embedder ->
                val tone = ShortArray(SAMPLE_RATE * 2) { i -> (8_000 * kotlin.math.sin(i * 0.05)).toInt().toShort() }
                checkNotNull(embedder.embed(tone)) { "The model gave no embedding" }
            }
        }
    }
}
