package io.github.igarashitm.shadowcast.ai

import io.github.igarashitm.shadowcast.lookup.AnswerPath

/**
 * A small language model for lookups on devices without Gemini Nano (#43): one LiteRT-LM file in a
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
    /** The weights' licence upstream, for the report and the credits. */
    val licence: String,
    val note: String = "",
    /** The languages it explains well, as base tags, or [ANY_LANGUAGE] for a general model. */
    val languages: Set<String> = setOf(ANY_LANGUAGE),
    val role: Role = Role.CANDIDATE,
    /**
     * How its explanations reach a lookup language other than English: in English, translated by
     * the model itself, unless device tests (#73) show another path is better for it; the reason
     * is noted at the model.
     */
    val answerPath: AnswerPath = AnswerPath.ENGLISH_SELF,
) {
    /**
     * What the model is for (#43). The app offers one general model for every language: [DEFAULT],
     * or [LIGHT] where the default is too heavy ([LlmChoice.advise]). A [LANGUAGE] model is better
     * for its [languages] and only ever suggested, never switched to silently. A [CANDIDATE] is
     * only in the debug benchmark.
     */
    enum class Role { DEFAULT, LIGHT, LANGUAGE, CANDIDATE }

    fun supports(language: String): Boolean = ANY_LANGUAGE in languages || language in languages

    val url: String get() = "https://huggingface.co/$repo/resolve/$revision/$file"

    val summary: String get() = "${bytes / 1_000_000} MB, $licence" + if (note.isEmpty()) "" else ", $note"

    companion object {
        const val ANY_LANGUAGE = "*"
    }
}

/**
 * The models (#43 research): Apache-2.0 models from 0.6B to 2B parameters, as converted for
 * LiteRT-LM by litert-community, so their sizes are what the runtime loads. Gemma 4 E2B is the
 * default for every language, with Qwen3.5 0.8B as the light model for devices it is too heavy for;
 * the owner settles both after the benchmark on the TB336FU. The others are benchmark candidates.
 * Gemma 3 isn't here (its files need a Hugging Face login, and its terms an owner decision), nor
 * models under custom licences or only as GGUF, which needs another runtime ([LlmRuntime]).
 *
 * All explain in English and translate their own answer ([AnswerPath.ENGLISH_SELF]), with ML Kit
 * translating only when that translation isn't in the lookup language. In the owner's test on the
 * TB336FU (2026-12-06, Qwen3.5 0.8B, "behavioral interviews" in Japanese) the model's own
 * translation gave much better 意味 and ニュアンス than ML Kit's; asking in Japanese directly (#83)
 * had missed the meaning in context (2026-12-05).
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
            role = LlmModel.Role.LIGHT,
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
            role = LlmModel.Role.DEFAULT,
        ),
    )

    fun of(id: String): LlmModel? = ALL.firstOrNull { it.id == id }

    /** What the app offers: the general models and the per-language ones, not the benchmark candidates. */
    val OFFERED: List<LlmModel> get() = ALL.filter { it.role != LlmModel.Role.CANDIDATE }
}
