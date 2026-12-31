package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Direction
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Engine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which model translates what, how picked files are named, and a translator built from a model's files (#88). */
class TranslationModelTest {
    @Test
    fun elanMtHasAModelPerDirectionAndM2m100DoesBoth() {
        assertEquals(TranslationModel.ELAN_EN_JA, TranslationModel.of(Engine.ELAN_MT, Direction.EN_JA))
        assertEquals(TranslationModel.ELAN_JA_EN, TranslationModel.of(Engine.ELAN_MT, Direction.JA_EN))
        assertEquals(TranslationModel.M2M100, TranslationModel.of(Engine.M2M100, Direction.JA_EN))
        assertNull(TranslationModel.of(Engine.ML_KIT, Direction.EN_JA))
    }

    @Test
    fun onlyM2m100IsDownloadedAndItsFilesArePinned() {
        assertFalse(TranslationModel.ELAN_EN_JA.downloadable)
        assertTrue(TranslationModel.M2M100.downloadable)
        assertEquals(646_105_468L, TranslationModel.M2M100.downloadBytes)
        val encoder = TranslationModel.M2M100.files.first { it.name == TranslationModel.ENCODER }
        assertEquals(
            "https://huggingface.co/Xenova/m2m100_418M/resolve/9c374f0b7aca709787cea97b047bfbbd1559d177/" +
                "onnx/encoder_model_quantized.onnx",
            TranslationModel.M2M100.url(encoder),
        )
        assertTrue(TranslationModel.M2M100.files.all { it.sha256?.length == 64 })
    }

    @Test
    fun catIsLoadedFromItsOwnFilePerQuantization() {
        val int4 = TranslationModel.CAT_INT4
        assertEquals(int4, TranslationModel.of(Engine.CAT_INT4, Direction.EN_JA))
        assertNull(TranslationModel.of(Engine.CAT_INT4, Direction.JA_EN))
        assertFalse(int4.downloadable)
        assertEquals(int4.files.single().name, TranslationModel.localName(int4, "cat-translate-0.8b-int4.litertlm"))
        assertNull(TranslationModel.localName(int4, "cat-translate-0.8b-int8.litertlm"))
    }

    @Test
    fun pickedQuantizedFilesAreKeptUnderThePlainNames() {
        val model = TranslationModel.ELAN_EN_JA
        assertEquals("encoder_model.onnx", TranslationModel.localName(model, "encoder_model_quantized.onnx"))
        assertEquals("decoder_model_merged.onnx", TranslationModel.localName(model, "decoder_model_merged_int8.onnx"))
        assertEquals("source.spm", TranslationModel.localName(model, "source.spm"))
        assertNull(TranslationModel.localName(model, "decoder_model.onnx"))
        assertNull(TranslationModel.localName(model, "sentencepiece.bpe.model"))
    }

    private val spm = SentencePieceFixture.model(
        pieces = listOf(Triple("<unk>", 0f, 2), Triple("▁hi", -1f, 1), Triple("!", -2f, 1)),
        modelType = 1,
        dummyPrefix = true,
    )

    /** Records the source ids it gets and ends at once. */
    private class Recording : Seq2SeqModel {
        var source: IntArray? = null

        override fun start(source: IntArray): Seq2SeqSession {
            this.source = source
            return object : Seq2SeqSession {
                override fun next(token: Int) = floatArrayOf(1f, 0f, 0f, 0f)

                override fun close() = Unit
            }
        }
    }

    @Test
    fun anElanMtTranslatorEncodesWithTheSourceModel() {
        val files = mapOf(
            "vocab.json" to """{"</s>": 0, "<unk>": 1, "▁hi": 5, "!": 6, "<pad>": 3}""",
            "config.json" to """{"decoder_start_token_id": 3, "eos_token_id": 0, "pad_token_id": 3}""",
        )
        val model = Recording()
        val translator = TranslationModel.translator(
            TranslationModel.ELAN_EN_JA,
            Direction.EN_JA,
            { name -> if (name == "source.spm") spm else files.getValue(name).toByteArray() },
            model,
        )
        assertEquals("", translator.translate("hi!"))
        assertArrayEquals(intArrayOf(5, 6, 0), model.source)
    }

    @Test
    fun anM2m100TranslatorNamesBothLanguages() {
        val files = mapOf(
            "vocab.json" to """{"<s>": 0, "<pad>": 1, "</s>": 2, "<unk>": 3, "▁hi": 7}""",
            "config.json" to """{"decoder_start_token_id": 2, "eos_token_id": 2, "pad_token_id": 1}""",
            "tokenizer.json" to
                """{"added_tokens": [{"id": 10, "content": "__en__"}, {"id": 11, "content": "__ja__"}]}""",
        )
        val model = Recording()
        TranslationModel.translator(
            TranslationModel.M2M100,
            Direction.JA_EN,
            { name -> if (name == "sentencepiece.bpe.model") spm else files.getValue(name).toByteArray() },
            model,
        ).translate("hi")
        assertArrayEquals(intArrayOf(11, 7, 2), model.source)
    }
}
