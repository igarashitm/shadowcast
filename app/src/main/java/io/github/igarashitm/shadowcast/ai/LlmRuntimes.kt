package io.github.igarashitm.shadowcast.ai

/** The LLM runtimes this build uses for lookups and the debug benchmarks. */
object LlmRuntimes {
    fun create(): LlmRuntime = LiteRtLmRuntime()

    /** What runs [LlmModels.LFM], on devices that can ([LlmRuntime.available]). */
    fun japanese(): LlmRuntime = LfmLlamaRuntime()

    /** What runs [LlmModels.CAT], on the same devices. */
    fun translating(): LlmRuntime = CatLlamaRuntime(LlmModels.CAT.extra.single().name)
}
