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
    enum class Family { WHISPER, MOONSHINE, TRANSDUCER, NEMO_TRANSDUCER, NEMO_CTC, SENSE_VOICE }

    fun supports(language: String): Boolean = language in languages

    enum class Role { ENCODER, DECODER, JOINER, PREPROCESSOR, UNCACHED_DECODER, CACHED_DECODER, MODEL, TOKENS }

    data class ModelFile(val role: Role, val name: String, val bytes: Long, val sha256: String?)

    val bytes: Long get() = files.sumOf { it.bytes }

    /** Size and licence, as shown in the benchmark's model list and report. */
    val summary: String get() = "${bytes / 1_000_000} MB, $licence"

    fun file(role: Role): ModelFile = files.first { it.role == role }

    fun url(file: ModelFile): String = "https://huggingface.co/$repo/resolve/$revision/${file.name}"
}

/**
 * The speech recognition models Shadowcast can download: the two Parakeet models the transcription
 * engine offers ([PARAKEET]), and the other candidates the debug ASR benchmark compares, chosen in
 * #40 for sizes a low-end tablet might cope with and weight licences compatible with a GPL-3.0
 * release (#54): models are downloaded, never bundled, and non-commercial or research-only weights
 * are left out.
 */
object AsrModels {
    /** Parakeet TDT 0.6B v2: the most accurate (names, numbers, punctuation), 661 MB, about 1 GB of memory. */
    val PARAKEET_LARGE: AsrModel get() = of("parakeet-tdt-0.6b-v2")!!

    /** Parakeet TDT 110M: for devices with less memory or speed, 137 MB. */
    val PARAKEET_SMALL: AsrModel get() = of("parakeet-tdt-110m")!!

    /** What the transcription engine offers, larger first. */
    val PARAKEET: List<AsrModel> get() = listOf(PARAKEET_LARGE, PARAKEET_SMALL)

    private fun f(role: AsrModel.Role, name: String, bytes: Long, sha256: String? = null) =
        AsrModel.ModelFile(role, name, bytes, sha256)

    val ALL = listOf(
        AsrModel(
            id = "zipformer-small-en",
            name = "Zipformer small (LibriSpeech)",
            family = AsrModel.Family.TRANSDUCER,
            repo = "csukuangfj/sherpa-onnx-zipformer-small-en-2023-06-26",
            revision = "e8add5377a6cb7b629b5a0e08d6afe7a73442814",
            files = listOf(
                f(
                    AsrModel.Role.ENCODER,
                    "encoder-epoch-99-avg-1.int8.onnx",
                    26_015_366,
                    "3a6ac78a31cc2c60ca8c1e2e2f43c878fbbcaf051ada4900e0a42ef8ba53d375",
                ),
                f(
                    AsrModel.Role.DECODER,
                    "decoder-epoch-99-avg-1.int8.onnx",
                    1_307_236,
                    "f462ab9189ba6f9b2658774e6bf3d651913de54a3833655dc5e093e2f5e4c2b6",
                ),
                f(
                    AsrModel.Role.JOINER,
                    "joiner-epoch-99-avg-1.int8.onnx",
                    259_335,
                    "6b183b6ec656e4d3ca6b86d0aeca992dac14df80aae6b416d7c068d0ff2bd4d7",
                ),
                f(AsrModel.Role.TOKENS, "tokens.txt", 5_048),
            ),
            licence = "Apache-2.0",
        ),
        AsrModel(
            id = "zipformer-en",
            name = "Zipformer (LibriSpeech)",
            family = AsrModel.Family.TRANSDUCER,
            repo = "csukuangfj/sherpa-onnx-zipformer-en-2023-06-26",
            revision = "11a70a47ec5fd969c17b8d0818681d222a147781",
            files = listOf(
                f(
                    AsrModel.Role.ENCODER,
                    "encoder-epoch-99-avg-1.int8.onnx",
                    68_778_564,
                    "52a48f46c17b19a36fe3927c4d59479bb16eeb2493313ed82c4bf775c2cb8bc8",
                ),
                f(
                    AsrModel.Role.DECODER,
                    "decoder-epoch-99-avg-1.int8.onnx",
                    1_307_236,
                    "783cd6b23b8db8e14a43804ecf972ae96e71499cce799e334ab95c961800d797",
                ),
                f(
                    AsrModel.Role.JOINER,
                    "joiner-epoch-99-avg-1.int8.onnx",
                    259_335,
                    "48de5d6467a2ab1e72cb5c4d828330be06524d877bc458118b6a4198ca031357",
                ),
                f(AsrModel.Role.TOKENS, "tokens.txt", 5_048),
            ),
            licence = "Apache-2.0",
        ),
        AsrModel(
            id = "moonshine-tiny-en",
            name = "Moonshine tiny (English)",
            family = AsrModel.Family.MOONSHINE,
            repo = "csukuangfj/sherpa-onnx-moonshine-tiny-en-int8",
            revision = "bf2b762c076d8ea61e2af0b3851c9564fb77552e",
            files = listOf(
                f(
                    AsrModel.Role.PREPROCESSOR,
                    "preprocess.onnx",
                    6_800_738,
                    "f33addce61a143460fe753b5ee5b7db255e5140b5b779c065b94f6c83ff0bf4e",
                ),
                f(
                    AsrModel.Role.ENCODER,
                    "encode.int8.onnx",
                    18_249_187,
                    "8774dfba578de027ec6595c2c654a0836434489bc963a0db124a7f181f571acb",
                ),
                f(
                    AsrModel.Role.UNCACHED_DECODER,
                    "uncached_decode.int8.onnx",
                    53_216_096,
                    "216737000dd5881a17aa043f6bbd286add33e4c3b0ae257153e2ec15438bdc41",
                ),
                f(
                    AsrModel.Role.CACHED_DECODER,
                    "cached_decode.int8.onnx",
                    45_264_830,
                    "2aff28bba6a03d8dcf5c9feac45462629bae37317442299f28115ad09da773f6",
                ),
                f(AsrModel.Role.TOKENS, "tokens.txt", 436_688),
            ),
            licence = "MIT",
        ),
        AsrModel(
            id = "moonshine-base-en",
            name = "Moonshine base (English)",
            family = AsrModel.Family.MOONSHINE,
            repo = "csukuangfj/sherpa-onnx-moonshine-base-en-int8",
            revision = "052b0798ad1bf046a140fdd4efcd9426530fa3f5",
            files = listOf(
                f(
                    AsrModel.Role.PREPROCESSOR,
                    "preprocess.onnx",
                    14_077_290,
                    "ffa630d395c5ccf76f5d4954be5b882df76aaf6491519ec01fd82ea7a3819fb2",
                ),
                f(
                    AsrModel.Role.ENCODER,
                    "encode.int8.onnx",
                    50_311_494,
                    "7e38770f776f2e5583a53b052936005df2ba5c833d7e09c2a5fd796b94bf73e2",
                ),
                f(
                    AsrModel.Role.UNCACHED_DECODER,
                    "uncached_decode.int8.onnx",
                    122_120_451,
                    "c01f4b35093bcac20d352d23a75a539e772964579f9d024a90e5e6f09cae9987",
                ),
                f(
                    AsrModel.Role.CACHED_DECODER,
                    "cached_decode.int8.onnx",
                    99_983_837,
                    "2db74e51cedf64a8b1be3c8192e0bb5e4923af0e90bd9e87f8e8771873f8ea03",
                ),
                f(AsrModel.Role.TOKENS, "tokens.txt", 436_688),
            ),
            licence = "MIT",
        ),
        AsrModel(
            id = "whisper-tiny-en",
            name = "Whisper tiny.en",
            family = AsrModel.Family.WHISPER,
            repo = "csukuangfj/sherpa-onnx-whisper-tiny.en",
            revision = "d026532c022fa99fd789d6b32446a1df7b6bfc43",
            files = listOf(
                f(
                    AsrModel.Role.ENCODER,
                    "tiny.en-encoder.int8.onnx",
                    12_937_772,
                    "0ce578b827c94a961aacb8fa14b02f096504b337e5c94be37c36238cbe3e8bc6",
                ),
                f(
                    AsrModel.Role.DECODER,
                    "tiny.en-decoder.int8.onnx",
                    89_853_865,
                    "06c0e6ff6348d427e51839219d1c886c18cfdf411e629e33f5e1679bff9c1527",
                ),
                f(AsrModel.Role.TOKENS, "tiny.en-tokens.txt", 835_554),
            ),
            licence = "MIT",
        ),
        AsrModel(
            id = "whisper-base-en",
            name = "Whisper base.en",
            family = AsrModel.Family.WHISPER,
            repo = "csukuangfj/sherpa-onnx-whisper-base.en",
            revision = "59eea950fc76df2453efb57e6c0fd334548e8ffe",
            files = listOf(
                f(
                    AsrModel.Role.ENCODER,
                    "base.en-encoder.int8.onnx",
                    29_120_534,
                    "ef6b936f4c9b1d90a3b68634b60c4ed8576b26172b33c2535ec0e933c9edb823",
                ),
                f(
                    AsrModel.Role.DECODER,
                    "base.en-decoder.int8.onnx",
                    130_669_978,
                    "f7162ad6db2dbef16cfaeaa7f945b9d7dd9c1b8d472f6aca82f2273d185e4d41",
                ),
                f(AsrModel.Role.TOKENS, "base.en-tokens.txt", 835_554),
            ),
            licence = "MIT",
        ),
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
        AsrModel(
            id = "sense-voice-2025-09-09",
            name = "SenseVoice small (zh/en/ja/ko/yue)",
            family = AsrModel.Family.SENSE_VOICE,
            repo = "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09",
            revision = "355f4d4884d8afd08aef04b9007a8556d7b463b2",
            files = listOf(
                f(
                    AsrModel.Role.MODEL,
                    "model.int8.onnx",
                    237_115_547,
                    "12ca1a2ae7ecf3e0019ef2822307ee0b5cadc9196569e379b4c4026f8205276d",
                ),
                f(AsrModel.Role.TOKENS, "tokens.txt", 315_894),
            ),
            licence = "FunASR Model License 1.1",
            languages = setOf("zh", "en", "ja", "ko", "yue"),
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

    fun of(id: String): AsrModel? = ALL.firstOrNull { it.id == id }
}
