package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Direction
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Engine

/**
 * The translation benchmark's downloaded models (#88), each a folder of ONNX files (an int8
 * encoder and a merged decoder with its cache branch) plus its tokenizer files.
 *
 * ElanMT-BT (Mitsua, CC BY-SA 4.0) has no ONNX export of both directions, so the owner converts it
 * with scripts/translation-models and loads the files with the Debug screen's picker. M2M100 418M
 * comes from Xenova/m2m100_418M, a community ONNX export of Meta's MIT weights, pinned to a
 * revision and checked by size and SHA-256. CAT-Translate 0.8B (CyberAgent, MIT) is one LiteRT-LM
 * file per quantization, converted on a computer (#93) and loaded with the picker too; for
 * llama.cpp it's a GGUF file and the original model's tokenizer.
 */
enum class TranslationModel(
    val id: String,
    val label: String,
    val engine: Engine,
    /** The one direction a single-pair model translates, or null for M2M100, which does both. */
    val direction: Direction?,
    val files: List<ModelFile>,
) {
    ELAN_EN_JA("elan-mt-bt-en-ja", "ElanMT-BT en→ja", Engine.ELAN_MT, Direction.EN_JA, marianFiles()),
    ELAN_JA_EN("elan-mt-bt-ja-en", "ElanMT-BT ja→en", Engine.ELAN_MT, Direction.JA_EN, marianFiles()),
    M2M100(
        "m2m100-418m",
        "M2M100 418M",
        Engine.M2M100,
        null,
        listOf(
            ModelFile(
                ENCODER_FILE,
                "onnx/encoder_model_quantized.onnx",
                287_856_370,
                "13a94e354a9140764eb81102d77d3ec6952d796e6f113c651eeb3c3443da0386",
            ),
            ModelFile(
                DECODER_FILE,
                "onnx/decoder_model_merged_quantized.onnx",
                344_128_178,
                "007654bcabb6cea6fd3bde34ce933137b431330b3755781145d7b6906270b45a",
            ),
            ModelFile(
                "sentencepiece.bpe.model",
                "sentencepiece.bpe.model",
                2_423_393,
                "d8f7c76ed2a5e0822be39f0a4f95a55eb19c78f4593ce609e2edbc2aea4d380a",
            ),
            ModelFile(
                VOCAB_FILE,
                VOCAB_FILE,
                3_708_092,
                "b6e77e474aeea8f441363aca7614317c06381f3eacfe10fb9856d5081d1074cc",
            ),
            ModelFile(
                "tokenizer.json",
                "tokenizer.json",
                7_988_527,
                "03d9e111731c2d71f39a2c2a88499743e4c251385d07f0384b4349a23ba54363",
            ),
            ModelFile(
                CONFIG_FILE,
                CONFIG_FILE,
                908,
                "1dbdf77ddc7809acd4c54ccf0eab46f840b40174afb1b6f6de8787244e832938",
            ),
        ),
    ),
    CAT_INT4(
        "cat-translate-0.8b-int4",
        "CAT-Translate 0.8B int4 en→ja",
        Engine.CAT_INT4,
        Direction.EN_JA,
        listOf(ModelFile("cat-translate-0.8b-int4.litertlm")),
    ),
    CAT_INT8(
        "cat-translate-0.8b-int8",
        "CAT-Translate 0.8B int8 en→ja",
        Engine.CAT_INT8,
        Direction.EN_JA,
        listOf(ModelFile("cat-translate-0.8b-int8.litertlm")),
    ),
    CAT_Q4(
        "cat-translate-0.8b-q4_k_m",
        "CAT-Translate 0.8B Q4_K_M en→ja",
        Engine.CAT_Q4,
        Direction.EN_JA,
        listOf(ModelFile("CAT-Translate-0.8b-Q4_K_M.gguf"), ModelFile("tokenizer.model")),
    ),
    ;

    /** A file of the model: its [name] in the model's folder and, for a download, where it is and how it checks. */
    data class ModelFile(
        val name: String,
        val path: String? = null,
        val bytes: Long? = null,
        val sha256: String? = null,
    )

    val downloadable: Boolean get() = files.all { it.path != null }

    val downloadBytes: Long get() = files.sumOf { it.bytes ?: 0 }

    fun url(file: ModelFile): String? = file.path?.let {
        "https://huggingface.co/$M2M100_REPO/resolve/$M2M100_REVISION/$it"
    }

    companion object {
        const val ENCODER = ENCODER_FILE
        const val DECODER = DECODER_FILE
        const val VOCAB = VOCAB_FILE
        const val CONFIG = CONFIG_FILE
        const val M2M100_REPO = "Xenova/m2m100_418M"
        const val M2M100_REVISION = "9c374f0b7aca709787cea97b047bfbbd1559d177"

        /** The model [engine] translates [direction] with, or null for ML Kit. */
        fun of(engine: Engine, direction: Direction): TranslationModel? =
            entries.firstOrNull { it.engine == engine && (it.direction == null || it.direction == direction) }

        /**
         * The name a picked file is kept under in [model]'s folder, or null if the model has no such
         * file. Quantized exports name their ONNX files `encoder_model_quantized.onnx`,
         * `decoder_model_merged_int8.onnx` and so on; they're kept under the plain names.
         */
        fun localName(model: TranslationModel, picked: String): String? {
            val plain = picked.replace(Regex("_(quantized|int8|uint8)\\.onnx$"), ".onnx")
            return model.files.firstOrNull { it.name == plain }?.name
        }

        /**
         * A translator for [model] in [direction] over the ONNX [seq2seq] model, from its files as
         * [read] gives them: the source language's SentencePiece model, the vocabulary and the
         * config. M2M100's language tokens come from its tokenizer.json.
         */
        fun translator(
            model: TranslationModel,
            direction: Direction,
            read: (String) -> ByteArray,
            seq2seq: Seq2SeqModel,
        ): Seq2SeqTranslator {
            val vocab = Seq2SeqTokenizer.vocab(read(VOCAB).decodeToString())
            val config = Seq2SeqConfig.parse(read(CONFIG).decodeToString())
            return when (model.engine) {
                Engine.M2M100 -> {
                    val languages = Seq2SeqTokenizer.addedTokens(read("tokenizer.json").decodeToString())
                    val framing = Framing.M2M100(
                        languages["__${direction.source}__"] ?: error("No __${direction.source}__ token"),
                        languages["__${direction.target}__"] ?: error("No __${direction.target}__ token"),
                    )
                    val spm = SentencePiece.parse(read("sentencepiece.bpe.model"))
                    Seq2SeqTranslator(Seq2SeqTokenizer(spm, vocab), seq2seq, config, framing)
                }

                else -> {
                    val spm = SentencePiece.parse(read("source.spm"))
                    Seq2SeqTranslator(Seq2SeqTokenizer(spm, vocab), seq2seq, config, Framing.Marian)
                }
            }
        }
    }
}

private const val ENCODER_FILE = "encoder_model.onnx"
private const val DECODER_FILE = "decoder_model_merged.onnx"
private const val VOCAB_FILE = "vocab.json"
private const val CONFIG_FILE = "config.json"

private fun marianFiles() = listOf(
    TranslationModel.ModelFile(ENCODER_FILE),
    TranslationModel.ModelFile(DECODER_FILE),
    TranslationModel.ModelFile("source.spm"),
    TranslationModel.ModelFile("target.spm"),
    TranslationModel.ModelFile(VOCAB_FILE),
    TranslationModel.ModelFile(CONFIG_FILE),
)
