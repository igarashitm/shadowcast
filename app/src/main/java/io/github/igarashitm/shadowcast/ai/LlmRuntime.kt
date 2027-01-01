package io.github.igarashitm.shadowcast.ai

/**
 * An on-device LLM runtime, behind an interface so the lookup and benchmark logic stays plain
 * Kotlin: LiteRT-LM loads the `.litertlm` models that explain (#43), llama.cpp the GGUF
 * models, one that explains in Japanese and one that translates ([LlamaCppRuntime]).
 */
interface LlmRuntime {
    val name: String

    /** Whether this device can run it at all; its models aren't offered otherwise. */
    val available: Boolean get() = true

    /** Loads [model] (blocking, seconds); [gpu] asks for the GPU backend instead of the CPU. */
    fun load(model: java.io.File, cacheDir: java.io.File, gpu: Boolean): LoadedLlm
}

/** A loaded model: answers one prompt at a time as streamed pieces of text, about one per token. */
interface LoadedLlm : AutoCloseable {
    fun answer(prompt: String): kotlinx.coroutines.flow.Flow<String>
}
