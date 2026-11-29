package io.github.igarashitm.shadowcast.ai

/**
 * An on-device LLM runtime, behind an interface so the lookup and benchmark logic stays plain
 * Kotlin and another runtime can join: LiteRT-LM loads `.litertlm` files today (#43); a llama.cpp
 * runtime could add GGUF-only models later.
 */
interface LlmRuntime {
    val name: String

    /** Loads [model] (blocking, seconds); [gpu] asks for the GPU backend instead of the CPU. */
    fun load(model: java.io.File, cacheDir: java.io.File, gpu: Boolean): LoadedLlm
}

/** A loaded model: answers one prompt at a time as streamed pieces of text, about one per token. */
interface LoadedLlm : AutoCloseable {
    fun answer(prompt: String): kotlinx.coroutines.flow.Flow<String>
}
