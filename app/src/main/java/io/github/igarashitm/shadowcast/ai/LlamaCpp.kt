package io.github.igarashitm.shadowcast.ai

import io.github.igarashitm.shadowcast.debug.DebugLog
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** llama.cpp (MIT), which runs GGUF models on devices that can. */
abstract class LlamaCppRuntime : LlmRuntime {
    override val name = "llama.cpp"
    override val available: Boolean get() = LlamaNative.available

    protected fun check() {
        if (!available) throw IOException("llama.cpp can't run on this device")
    }

    protected companion object {
        const val CONTEXT_TOKENS = 1_024

        /** The fast cores of the TB336FU, where more threads didn't help (#93). */
        const val THREADS = CatPrompt.THREADS
    }
}

/**
 * CAT-Translate 0.8B on llama.cpp (MIT), English to Japanese (#93), as an [LlmRuntime] whose "prompt"
 * is the text to translate; the answer is the whole translation at once. The model's own
 * tokenizer.model has to be next to the GGUF file as [tokenizer]: the ids of the GGUF's are wrong.
 */
class CatLlamaRuntime(private val tokenizer: String) : LlamaCppRuntime() {
    override fun load(model: File, cacheDir: File, gpu: Boolean): LoadedLlm {
        check()
        return CatLlama(model, SentencePiece.parse(File(model.parentFile, tokenizer).readBytes()))
    }
}

/** The loaded model. One translation at a time; [close] only once the last one has ended. */
private class CatLlama(model: File, private val tokenizer: SentencePiece) : LoadedLlm {
    private val prompt = CatPrompt(tokenizer)
    private val handle = LlamaNative.load(model.path, CatPrompt.THREADS, MAX_TOKENS)

    init {
        if (handle == 0L) throw IOException("llama.cpp couldn't load ${model.name}")
    }

    /** Cancelling stops the native code and waits for it, so the model can be closed right after. */
    override fun answer(prompt: String): Flow<String> = flow {
        val text = coroutineScope {
            LlamaNative.stop(handle, false)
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
                LlamaNative.stop(handle, true)
                throw e
            }
        }
        emit(text)
    }

    private fun translate(text: String): String {
        val ids = prompt.ids(text)
        if (ids.size + MAX_OUTPUT_TOKENS > MAX_TOKENS) throw IOException("${ids.size} tokens are too many to translate")
        val out = LlamaNative.generate(handle, ids, MAX_OUTPUT_TOKENS, prompt.end)
            ?: throw IOException("llama.cpp couldn't translate a text of ${text.length} characters")
        return tokenizer.decode(out).trim()
    }

    override fun close() = LlamaNative.free(handle)

    private companion object {
        const val MAX_TOKENS = 1_024
        const val MAX_OUTPUT_TOKENS = 320
    }
}

/**
 * LFM2.5 1.2B JP on llama.cpp, with its file's own tokenizer: on 16 prompts that gave the ids of the
 * original model's. The prompts are [LfmPrompt]s, and what they all start with is read once per load:
 * the state after it is kept, as it's three quarters of a prompt and took most of the wait (#93).
 */
class LfmLlamaRuntime : LlamaCppRuntime() {
    override fun load(model: File, cacheDir: File, gpu: Boolean): LoadedLlm {
        check()
        return LfmLlama(model)
    }

    /** One answer at a time; [close] only once the last one has ended. */
    private class LfmLlama(model: File) : LoadedLlm {
        private val handle = LlamaNative.load(model.path, THREADS, CONTEXT_TOKENS)
        private var kept = false

        init {
            if (handle == 0L) throw IOException("llama.cpp couldn't load ${model.name}")
        }

        /** Cancelling stops the native code and waits for it, so the model can be closed right after. */
        override fun answer(prompt: String): Flow<String> = flow {
            LlamaNative.stop(handle, false)
            val started = System.currentTimeMillis()
            if (!kept) {
                kept = native { LlamaNative.keep(handle, ids(LfmPrompt.START)) }
                if (!kept) throw IOException("llama.cpp couldn't read the prompt's start")
                DebugLog.i(TAG, "Read the prompt's start in ${System.currentTimeMillis() - started} ms")
            }
            val ids = ids(prompt)
            if (ids.size + LfmPrompt.MAX_ANSWER_TOKENS > CONTEXT_TOKENS) {
                throw IOException("${ids.size} tokens are too many to explain")
            }
            val read = System.currentTimeMillis()
            if (!native { LlamaNative.start(handle, ids, LfmPrompt.REPEAT_PENALTY) }) {
                throw IOException("llama.cpp couldn't read a prompt of ${ids.size} tokens")
            }
            DebugLog.i(TAG, "Read the prompt (${ids.size} tokens) in ${System.currentTimeMillis() - read} ms")
            val text = Utf8Pieces()
            for (i in 1..LfmPrompt.MAX_ANSWER_TOKENS) {
                val piece = native { LlamaNative.next(handle) } ?: throw IOException("llama.cpp stopped answering")
                if (piece.isEmpty()) break
                text.add(piece).takeIf { it.isNotEmpty() }?.let { emit(it) }
            }
        }.flowOn(Dispatchers.Default)

        private fun ids(text: String): IntArray =
            LlamaNative.tokenize(handle, text.toByteArray()) ?: throw IOException("llama.cpp couldn't tokenize a text")

        /** Runs [block], a native call; a cancelled caller stops it, and still waits until it has ended. */
        private suspend fun <T> native(block: () -> T): T = coroutineScope {
            val call = async { block() }
            try {
                call.await()
            } catch (e: CancellationException) {
                LlamaNative.stop(handle, true)
                throw e
            }
        }

        override fun close() = LlamaNative.free(handle)
    }

    private companion object {
        const val TAG = "Llm"
    }
}

/** The functions of app/src/main/cpp/llama_jni.cpp, which describes them. */
internal object LlamaNative {
    /**
     * Whether this build and device can run llama.cpp: the library is only built for arm64, with
     * instructions (dot product, fp16) that the oldest arm64 processors lack.
     */
    val available: Boolean by lazy {
        try {
            System.loadLibrary("llama_jni")
            supported()
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    external fun supported(): Boolean

    external fun load(path: String, threads: Int, tokens: Int): Long

    external fun generate(handle: Long, prompt: IntArray, max: Int, end: Int): IntArray?

    external fun tokenize(handle: Long, text: ByteArray): IntArray?

    external fun keep(handle: Long, ids: IntArray): Boolean

    external fun start(handle: Long, prompt: IntArray, penalty: Float): Boolean

    external fun next(handle: Long): ByteArray?

    external fun stop(handle: Long, stopped: Boolean)

    external fun free(handle: Long)
}
