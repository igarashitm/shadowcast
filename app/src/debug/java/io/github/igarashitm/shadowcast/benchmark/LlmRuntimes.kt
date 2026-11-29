package io.github.igarashitm.shadowcast.benchmark

/** Debug builds run the LLM lookup benchmark (#43) with LiteRT-LM. */
object LlmRuntimes {
    fun create(): LlmRuntime? = LiteRtLmRuntime()
}
