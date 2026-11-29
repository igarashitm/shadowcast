package io.github.igarashitm.shadowcast.benchmark

/** Release builds have no LLM runtime: the LLM lookup benchmark (#43) is debug-only. */
object LlmRuntimes {
    fun create(): LlmRuntime? = null
}
