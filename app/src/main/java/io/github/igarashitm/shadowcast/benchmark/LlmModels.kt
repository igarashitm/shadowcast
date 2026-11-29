package io.github.igarashitm.shadowcast.benchmark

/**
 * A small language model the LLM lookup benchmark (#43) can download: one LiteRT-LM file in a
 * Hugging Face repository pinned to [revision], checked against its size and SHA-256.
 */
data class LlmModel(
    val id: String,
    val name: String,
    val repo: String,
    val revision: String,
    val file: String,
    val bytes: Long,
    val sha256: String,
    /** The weights' licence upstream, for the report. */
    val licence: String,
    val note: String = "",
) {
    val url: String get() = "https://huggingface.co/$repo/resolve/$revision/$file"

    val summary: String get() = "${bytes / 1_000_000} MB, $licence" + if (note.isEmpty()) "" else ", $note"
}

/**
 * The candidates (#43 research): Apache-2.0 models from 0.6B to 2B parameters, as converted for
 * LiteRT-LM by litert-community, so their sizes are what the runtime loads. Gemma 3 isn't here: its
 * files need a Hugging Face login and its terms an owner decision. Gemma 4 E2B is Apache-2.0 but
 * likely too large for a 4 GB device; it is the comparison point.
 */
object LlmModels {
    val ALL = listOf(
        LlmModel(
            "qwen3.5-0.8b",
            "Qwen3.5 0.8B (4/8-bit)",
            "litert-community/Qwen3.5-0.8B",
            "7c656dc9e84b135df6b702e54fbe14a05c67abb8",
            "Qwen3.5-0.8B_mixed48_h1024.litertlm",
            486_539_264,
            "61c65dbcaa86461184df1b60a82941c5d3e65fb535411d1b2192ccf222e98b35",
            "Apache-2.0",
        ),
        LlmModel(
            "qwen3-0.6b",
            "Qwen3 0.6B (4-bit)",
            "litert-community/Qwen3-0.6B",
            "8d42ab5f1db14cad987fac57aeb17d070f9e180d",
            "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
            343_490_560,
            "bf1aba9ce8d963124407353c6aa4cbf72eba78db21ae133de983eac672ce83e0",
            "Apache-2.0",
        ),
        LlmModel(
            "qwen3-1.7b",
            "Qwen3 1.7B (4-bit)",
            "litert-community/Qwen3-1.7B",
            "c421cc3775575372ac2ca4aa1bebc97300ae36b6",
            "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            977_184_032,
            "2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8",
            "Apache-2.0",
        ),
        LlmModel(
            "qwen2.5-1.5b",
            "Qwen2.5 1.5B Instruct (8-bit)",
            "litert-community/Qwen2.5-1.5B-Instruct",
            "60257f9f1d00ca1f24cc5ce3b829b4139be1ca2b",
            "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
            1_597_922_856,
            "c4a9b7289365ab80fe599b844b77ad253eb3c53fb0e5d963d699146a6f01255e",
            "Apache-2.0",
        ),
        LlmModel(
            "gemma-4-e2b",
            "Gemma 4 E2B",
            "litert-community/gemma-4-E2B-it-litert-lm",
            "2e12bfd869b2962984f97a1f2a26807316d534cc",
            "gemma-4-E2B-it.litertlm",
            2_588_147_712,
            "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
            "Apache-2.0",
            "comparison; may not fit in 4 GB",
        ),
    )

    fun of(id: String): LlmModel? = ALL.firstOrNull { it.id == id }
}

/**
 * An on-device LLM runtime, behind an interface so the benchmark's logic stays plain Kotlin and
 * the runtime (LiteRT-LM, #43) is in debug builds only: release builds have none
 * (`LlmRuntimes.create()` returns null there), so they carry no runtime's native libraries.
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
