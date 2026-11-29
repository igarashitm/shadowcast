package io.github.igarashitm.shadowcast.asr

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.io.File

/**
 * A sherpa-onnx offline recognizer for one [AsrModel] whose files are in [dir], for the Parakeet
 * engine and the ASR benchmark (#40). Recognizes one phrase at a time on the CPU; thin on purpose,
 * as it can only be exercised on a device.
 */
class SherpaOfflineAsr(model: AsrModel, dir: File, threads: Int = 2) : AutoCloseable {
    private val recognizer = OfflineRecognizer(config = config(model, dir, threads))

    /** What one phrase was recognized as, and whether the engine gave token timestamps for it. */
    data class Recognized(val text: String, val hasTimestamps: Boolean)

    fun recognize(samples: ShortArray): Recognized =
        recognizeTokens(samples).let { Recognized(it.text, it.timestampsSec.isNotEmpty()) }

    /** One phrase's text with its tokens, their start times and (Parakeet TDT) durations. */
    fun recognizeTokens(samples: ShortArray): RecognizedTokens {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(FloatArray(samples.size) { samples[it] / 32_768f }, SAMPLE_RATE)
            recognizer.decode(stream)
            val result = recognizer.getResult(stream)
            return RecognizedTokens(
                result.text.trim(),
                result.tokens.toList(),
                result.timestamps,
                result.durations.takeIf { it.size == result.tokens.size },
            )
        } finally {
            stream.release()
        }
    }

    override fun close() = recognizer.release()

    private companion object {
        const val SAMPLE_RATE = 16_000

        fun config(model: AsrModel, dir: File, threads: Int): OfflineRecognizerConfig {
            fun path(role: AsrModel.Role) = File(dir, model.file(role).name).path
            val models = OfflineModelConfig().apply {
                tokens = path(AsrModel.Role.TOKENS)
                numThreads = threads
                when (model.family) {
                    AsrModel.Family.WHISPER -> whisper = OfflineWhisperModelConfig().apply {
                        encoder = path(AsrModel.Role.ENCODER)
                        decoder = path(AsrModel.Role.DECODER)
                        language = "en"
                        task = "transcribe"
                    }

                    AsrModel.Family.MOONSHINE -> moonshine = OfflineMoonshineModelConfig().apply {
                        preprocessor = path(AsrModel.Role.PREPROCESSOR)
                        encoder = path(AsrModel.Role.ENCODER)
                        uncachedDecoder = path(AsrModel.Role.UNCACHED_DECODER)
                        cachedDecoder = path(AsrModel.Role.CACHED_DECODER)
                    }

                    AsrModel.Family.TRANSDUCER, AsrModel.Family.NEMO_TRANSDUCER -> {
                        transducer = OfflineTransducerModelConfig().apply {
                            encoder = path(AsrModel.Role.ENCODER)
                            decoder = path(AsrModel.Role.DECODER)
                            joiner = path(AsrModel.Role.JOINER)
                        }
                        if (model.family == AsrModel.Family.NEMO_TRANSDUCER) modelType = "nemo_transducer"
                    }

                    AsrModel.Family.NEMO_CTC ->
                        nemo =
                            OfflineNemoEncDecCtcModelConfig(model = path(AsrModel.Role.MODEL))

                    AsrModel.Family.SENSE_VOICE -> senseVoice = OfflineSenseVoiceModelConfig().apply {
                        this.model = path(AsrModel.Role.MODEL)
                        language = "en"
                        useInverseTextNormalization = true
                    }
                }
            }
            return OfflineRecognizerConfig().apply { modelConfig = models }
        }
    }
}
