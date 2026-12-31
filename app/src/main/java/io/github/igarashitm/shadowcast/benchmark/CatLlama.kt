package io.github.igarashitm.shadowcast.benchmark

import java.io.File
import java.io.IOException

/**
 * CAT-Translate 0.8B on llama.cpp, English to Japanese (#93). The library is only in debug builds, and only for arm64 (buildLlamaCpp in app/build.gradle.kts).
 * [tokenizer] is the model's original one: the ids of the GGUF file's own are wrong.
 */
class CatLlama(model: File, private val tokenizer: SentencePiece) : AutoCloseable {
    private val prompt = CatPrompt(tokenizer)
    private var handle = 0L

    init {
        try {
            System.loadLibrary("cat_llama")
        } catch (e: UnsatisfiedLinkError) {
            throw IOException("This build has no llama.cpp for this device: use a debug build on an arm64 one", e)
        }
        if (!CatLlamaNative.supported()) {
            throw IOException("This device's processor is too old for the llama.cpp build: use another model")
        }
        handle = CatLlamaNative.load(model.path, THREADS, MAX_TOKENS)
        if (handle == 0L) throw IOException("llama.cpp couldn't load ${model.name}: load the file again")
    }

    /** Blocking: a second or so per sentence. */
    fun translate(text: String): String {
        val out = CatLlamaNative.generate(handle, prompt.ids(text), MAX_OUTPUT_TOKENS, prompt.end)
            ?: throw IOException("llama.cpp couldn't translate a sentence of ${text.length} characters")
        return tokenizer.decode(out).trim()
    }

    override fun close() {
        if (handle != 0L) CatLlamaNative.free(handle)
        handle = 0L
    }

    companion object {
        /** The fast cores of the TB336FU, where more threads didn't help (#93). */
        const val THREADS = 2
        private const val MAX_TOKENS = 1_024
        private const val MAX_OUTPUT_TOKENS = 320
    }
}

/** The functions of app/src/debug/cpp/cat_llama.cpp, which describes them. */
internal object CatLlamaNative {
    external fun supported(): Boolean

    external fun load(path: String, threads: Int, tokens: Int): Long

    external fun generate(handle: Long, prompt: IntArray, max: Int, end: Int): IntArray?

    external fun free(handle: Long)
}
