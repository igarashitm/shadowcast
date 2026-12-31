package io.github.igarashitm.shadowcast.ai

/** The LLM runtime this build uses for lookups and the debug benchmark (#43). */
object LlmRuntimes {
    fun create(): LlmRuntime = LiteRtLmRuntime()

    /** What runs [LlmModels.CAT], on devices that can ([LlmRuntime.available]). */
    fun translating(): LlmRuntime = CatLlamaRuntime(LlmModels.CAT.extra.single().name)
}
