package io.github.igarashitm.shadowcast.asr

/**
 * A speech recognition model for the Parakeet engine and the ASR benchmark (#40), as int8 files in a sherpa-onnx
 * Hugging Face repository pinned to one [revision]. Downloading the files one by one fetches only
 * the int8 weights, where the release tarballs also carry fp32 ones, and every weight file has a
 * SHA-256 to check (token lists are small text files without one; their size is checked).
 */
data class AsrModel(
    val id: String,
    val name: String,
    val family: Family,
    val repo: String,
    val revision: String,
    val files: List<ModelFile>,
    /** The upstream licence of the weights, for the report and the credits it would need. */
    val licence: String,
    /** The languages it recognizes (base tags); the benchmark runs it only on audio in one of them (#60). */
    val languages: Set<String> = setOf("en"),
) {
    enum class Family { TRANSDUCER, NEMO_TRANSDUCER, NEMO_CTC }

    fun supports(language: String): Boolean = language in languages

    enum class Role { ENCODER, DECODER, JOINER, MODEL, TOKENS }

    data class ModelFile(val role: Role, val name: String, val bytes: Long, val sha256: String?)

    val bytes: Long get() = files.sumOf { it.bytes }

    /** Size and licence, as shown in the benchmark's model list and report. */
    val summary: String get() = "${bytes / 1_000_000} MB, $licence"

    fun file(role: Role): ModelFile = files.first { it.role == role }

    fun url(file: ModelFile): String = "https://huggingface.co/$repo/resolve/$revision/${file.name}"
}

/**
 * The speech recognition models Shadowcast can download: the two Parakeet models the transcription
 * engine offers ([PARAKEET]), and the Japanese candidates the debug ASR benchmark compares (#60).
 * Their weight licences are compatible with a GPL-3.0 release (#54): models are downloaded, never
 * bundled, and non-commercial or research-only weights are left out.
 *
 * The other candidates of #40 are gone: Zipformer writes no punctuation, and Moonshine and Whisper
 * give no word times here. SenseVoice isn't a candidate of #60. Their files are deleted
 * ([REMOVED]).
 */
object AsrModels {
    /** Parakeet TDT 0.6B v2, "High accuracy": better with names and numbers, 661 MB, about 1 GB of memory. */
    val PARAKEET_LARGE: AsrModel get() = of("parakeet-tdt-0.6b-v2")!!

    /** Parakeet TDT 110M, "Standard": what [ModelAdvisor] recommends, 136 MB. */
    val PARAKEET_SMALL: AsrModel get() = of("parakeet-tdt-110m")!!

    /** What the transcription engine offers, larger first. */
    val PARAKEET: List<AsrModel> get() = listOf(PARAKEET_LARGE, PARAKEET_SMALL)

    private fun f(role: AsrModel.Role, name: String, bytes: Long, sha256: String? = null) =
        AsrModel.ModelFile(role, name, bytes, sha256)

    val ALL = listOf(
        AsrModel(
            id = "parakeet-tdt-0.6b-v2",
            name = "Parakeet TDT 0.6B v2",
            family = AsrModel.Family.NEMO_TRANSDUCER,
            repo = "csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8",
            revision = "84b478d541cdbf0c296a7ab5f1e20a6f8f998114",
            files = listOf(
                f(
                    AsrModel.Role.ENCODER,
                    "encoder.int8.onnx",
                    652_282_309,
                    "92a10bd9c23936ea0566c29f963bc57c2a5df4261b6a8921c39abea66557ca8b",
                ),
                f(
                    AsrModel.Role.DECODER,
                    "decoder.int8.onnx",
                    7_257_753,
                    "4d097bae3bac5c96018d5293ba39f1b657296102b142affda40378f38b020f41",
                ),
                f(
                    AsrModel.Role.JOINER,
                    "joiner.int8.onnx",
                    1_739_080,
                    "77a29f3e5ac7d37074e0af465391b80f314015d5b97f0f90c6c7767f1d56f428",
                ),
                f(AsrModel.Role.TOKENS, "tokens.txt", 9_384),
            ),
            licence = "CC-BY-4.0 (NVIDIA)",
        ),
        AsrModel(
            id = "parakeet-tdt-110m",
            name = "Parakeet TDT 110M",
            family = AsrModel.Family.NEMO_TRANSDUCER,
            // k2-fsa publishes this int8 model only as a release tarball; this mirror's files were
            // checked byte for byte against sherpa-onnx-nemo-parakeet_tdt_transducer_110m-en-36000-int8.tar.bz2.
            repo = "punitd/sherpa-onnx-nemo-parakeet_tdt_transducer_110m-en-36000-int8",
            revision = "66a4fa70643dc7ce25c9b38b2f87e1b35ddad33d",
            files = listOf(
                f(
                    AsrModel.Role.ENCODER,
                    "encoder.int8.onnx",
                    131_113_202,
                    "0f35509ddeb9b39002fb077d979a9fe74f06eb0bc4dd5c34f512f82e5111d657",
                ),
                f(
                    AsrModel.Role.DECODER,
                    "decoder.int8.onnx",
                    3_955_863,
                    "f7c331c5504c2e593c76ed22b728e3f554af6c4a383dde862e719ced08b1da19",
                ),
                f(
                    AsrModel.Role.JOINER,
                    "joiner.int8.onnx",
                    1_411_403,
                    "bf7dff69e9f2cdbe9943d70da358f38b361c115ba0105bae7e908e0d6ec782f6",
                ),
                f(
                    AsrModel.Role.TOKENS,
                    "tokens.txt",
                    9_953,
                    "450e56bd2f036fe5b6aa821865838cc5aa9d8b0106134ce9a9ba0664abe6cd10",
                ),
            ),
            licence = "CC-BY-4.0 (NVIDIA)",
        ),
        // Japanese candidates (#60): ReazonSpeech's Zipformer from its own repository, with the
        // fp32 decoder that sherpa-onnx's packaged int8 model also uses (int8 encoder and joiner).
        AsrModel(
            id = "reazonspeech-k2-v2-ja",
            name = "ReazonSpeech k2 v2 Zipformer (ja)",
            family = AsrModel.Family.TRANSDUCER,
            repo = "reazon-research/reazonspeech-k2-v2",
            revision = "291488c8151be24d7da4bf7af26e533fad96e407",
            files = listOf(
                f(
                    AsrModel.Role.ENCODER,
                    "encoder-epoch-99-avg-1.int8.onnx",
                    154_670_139,
                    "2c7bd08a8a99f9ddd0d9e458456577b1f6279214e51426f114f9eced44c54e1d",
                ),
                f(
                    AsrModel.Role.DECODER,
                    "decoder-epoch-99-avg-1.onnx",
                    11_767_836,
                    "58b18211ae06265466bfa17172dab574df94f76c8bcb61a3640c28ba860e4124",
                ),
                f(
                    AsrModel.Role.JOINER,
                    "joiner-epoch-99-avg-1.int8.onnx",
                    2_696_970,
                    "49cc7ea1d3d35a40a27442db5e89996da64bf0e683a903dce76e99e57a12e4de",
                ),
                f(AsrModel.Role.TOKENS, "tokens.txt", 45_754),
            ),
            licence = "Apache-2.0",
            languages = setOf("ja"),
        ),
        // Only the CTC branch of NVIDIA's hybrid TDT/CTC model is exported for sherpa-onnx.
        AsrModel(
            id = "parakeet-tdt-ctc-0.6b-ja",
            name = "Parakeet TDT-CTC 0.6B ja (CTC)",
            family = AsrModel.Family.NEMO_CTC,
            repo = "csukuangfj/sherpa-onnx-nemo-parakeet-tdt_ctc-0.6b-ja-35000-int8",
            revision = "bef18eb066808c90bd0f5df5be685767b0732de8",
            files = listOf(
                f(
                    AsrModel.Role.MODEL,
                    "model.int8.onnx",
                    655_542_604,
                    "3addd00ef5bd1742078389e540b77394e4a508bdf2f4c9ad1b4a76d93e76598e",
                ),
                f(AsrModel.Role.TOKENS, "tokens.txt", 28_557),
            ),
            licence = "CC-BY-4.0 (NVIDIA)",
            languages = setOf("ja"),
        ),
    )

    /** Ids of former benchmark models, whose folders [AsrModelStore.deleteRemoved] clears; never one in [ALL]. */
    val REMOVED = listOf(
        "zipformer-small-en",
        "zipformer-en",
        "moonshine-tiny-en",
        "moonshine-base-en",
        "whisper-tiny-en",
        "whisper-base-en",
        "sense-voice-2025-09-09",
    )

    fun of(id: String): AsrModel? = ALL.firstOrNull { it.id == id }
}
