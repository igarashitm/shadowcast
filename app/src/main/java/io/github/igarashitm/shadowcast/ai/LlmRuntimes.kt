package io.github.igarashitm.shadowcast.ai

/** The LLM runtime this build uses for lookups and the debug benchmark (#43). */
object LlmRuntimes {
    fun create(): LlmRuntime = LiteRtLmRuntime()
}
