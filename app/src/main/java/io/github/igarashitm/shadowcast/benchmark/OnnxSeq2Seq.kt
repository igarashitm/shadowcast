package io.github.igarashitm.shadowcast.benchmark

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * A Hugging Face encoder-decoder model exported to ONNX (Optimum's layout: `encoder_model.onnx` and
 * `decoder_model_merged.onnx`), run with ONNX Runtime for the translation benchmark (#88). Glue over
 * [Seq2SeqModel]; the decoding itself is [GreedyDecoder].
 *
 * The merged decoder has two branches: the first step runs without a cache (`use_cache_branch`
 * false, empty past tensors) and returns the encoder's and its own keys and values; later steps
 * feed one token with those. The encoder's cache stays as the first step made it.
 */
class OnnxSeq2Seq(dir: File, threads: Int) :
    Seq2SeqModel,
    AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }
    private val encoder = env.createSession(File(dir, TranslationModel.ENCODER).path, options)
    private val decoder = env.createSession(File(dir, TranslationModel.DECODER).path, options)

    /** Each past input with its shape: batch, heads, length (empty on the first step), head size. */
    private val pastShapes: Map<String, LongArray> = decoder.inputInfo
        .filterKeys { it.startsWith(PAST) }
        .mapValues { (_, node) ->
            val shape = (node.info as TensorInfo).shape
            longArrayOf(1, shape[1], 0, shape[3])
        }

    override fun start(source: IntArray): Seq2SeqSession {
        val shape = longArrayOf(1, source.size.toLong())
        val ids = OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(source.size) { source[it].toLong() }), shape)
        val mask = OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(source.size) { 1 }), shape)
        val hidden = ids.use {
            encoder.run(mapOf("input_ids" to ids, "attention_mask" to mask)).use { out ->
                val tensor = out.get(0) as OnnxTensor
                OnnxTensor.createTensor(env, copy(tensor.floatBuffer), tensor.info.shape)
            }
        }
        return Session(mask, hidden)
    }

    private inner class Session(private val mask: OnnxTensor, private val hidden: OnnxTensor) : Seq2SeqSession {
        private var first: OrtSession.Result? = null
        private var previous: OrtSession.Result? = null
        private var past: Map<String, OnnxTensor> = emptyMap()
        private val empty = pastShapes.mapValues { (_, shape) ->
            OnnxTensor.createTensor(env, FloatBuffer.allocate(0), shape)
        }

        override fun next(token: Int): FloatArray {
            val cached = first != null
            val input = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(token.toLong())), longArrayOf(1, 1))
            val branch = OnnxTensor.createTensor(env, booleanArrayOf(cached))
            val result = try {
                decoder.run(
                    mapOf(
                        "input_ids" to input,
                        "encoder_attention_mask" to mask,
                        "encoder_hidden_states" to hidden,
                        "use_cache_branch" to branch,
                    ) + (if (cached) past else empty),
                )
            } finally {
                input.close()
                branch.close()
            }
            val presents = result.associate { (name, value) -> name.replace(PRESENT, PAST) to value as OnnxTensor }
                .filterKeys { it in pastShapes }
            if (cached) {
                past = past + presents.filterKeys { it.contains(DECODER_CACHE) }
                previous?.close()
                previous = result
            } else {
                past = presents
                first = result
            }
            return copy((result.get(LOGITS).get() as OnnxTensor).floatBuffer).array()
        }

        override fun close() {
            previous?.close()
            first?.close()
            for (tensor in empty.values) tensor.close()
            mask.close()
            hidden.close()
        }
    }

    override fun close() {
        decoder.close()
        encoder.close()
        options.close()
    }

    private fun copy(buffer: FloatBuffer): FloatBuffer {
        val out = FloatBuffer.allocate(buffer.remaining())
        out.put(buffer)
        out.flip()
        return out
    }

    private companion object {
        const val PAST = "past_key_values."
        const val PRESENT = "present."
        const val DECODER_CACHE = ".decoder."
        const val LOGITS = "logits"
    }
}
