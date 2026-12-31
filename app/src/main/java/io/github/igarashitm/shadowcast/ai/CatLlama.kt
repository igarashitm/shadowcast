package io.github.igarashitm.shadowcast.ai

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * CAT-Translate 0.8B on llama.cpp (MIT), English to Japanese (#93), as an [LlmRuntime] whose "prompt"
 * is the text to translate; the answer is the whole translation at once. The model's own
 * tokenizer.model has to be next to the GGUF file as [tokenizer]: the ids of the GGUF's are wrong.
 */
class CatLlamaRuntime(private val tokenizer: String) : LlmRuntime {
    override val name = "llama.cpp"

    /**
     * Whether this build and device can run it: the library is only built for arm64, with
     * instructions (dot product, fp16) that the oldest arm64 processors lack.
     */
    override val available: Boolean by lazy {
        try {
            System.loadLibrary("cat_llama")
            CatLlamaNative.supported()
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    override fun load(model: File, cacheDir: File, gpu: Boolean): LoadedLlm {
        if (!available) throw IOException("llama.cpp can't run on this device")
        return CatLlama(model, SentencePiece.parse(File(model.parentFile, tokenizer).readBytes()))
    }
}

/** The loaded model. One translation at a time; [close] only once the last one has ended. */
private class CatLlama(model: File, private val tokenizer: SentencePiece) : LoadedLlm {
    private val prompt = CatPrompt(tokenizer)
    private val handle = CatLlamaNative.load(model.path, CatPrompt.THREADS, MAX_TOKENS)

    init {
        if (handle == 0L) throw IOException("llama.cpp couldn't load ${model.name}")
    }

    /** Cancelling stops the native code and waits for it, so the model can be closed right after. */
    override fun answer(prompt: String): Flow<String> = flow {
        val text = coroutineScope {
            CatLlamaNative.stop(handle, false)
            val translation = async(Dispatchers.Default) {
                try {
                    translate(prompt)
                } catch (e: IOException) {
                    ensureActive()
                    throw e
                }
            }
            try {
                translation.await()
            } catch (e: CancellationException) {
                CatLlamaNative.stop(handle, true)
                throw e
            }
        }
        emit(text)
    }

    private fun translate(text: String): String {
        val ids = prompt.ids(text)
        if (ids.size + MAX_OUTPUT_TOKENS > MAX_TOKENS) throw IOException("${ids.size} tokens are too many to translate")
        val out = CatLlamaNative.generate(handle, ids, MAX_OUTPUT_TOKENS, prompt.end)
            ?: throw IOException("llama.cpp couldn't translate a text of ${text.length} characters")
        return tokenizer.decode(out).trim()
    }

    override fun close() = CatLlamaNative.free(handle)

    private companion object {
        const val MAX_TOKENS = 1_024
        const val MAX_OUTPUT_TOKENS = 320
    }
}

/** The functions of app/src/main/cpp/cat_llama.cpp, which describes them. */
internal object CatLlamaNative {
    external fun supported(): Boolean

    external fun load(path: String, threads: Int, tokens: Int): Long

    external fun generate(handle: Long, prompt: IntArray, max: Int, end: Int): IntArray?

    external fun stop(handle: Long, stopped: Boolean)

    external fun free(handle: Long)
}
