package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.ai.SentencePiece
import io.github.igarashitm.shadowcast.ai.SentencePiece.ModelType
import io.github.igarashitm.shadowcast.ai.SentencePiece.Piece
import io.github.igarashitm.shadowcast.ai.SentencePiece.PieceType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Framing, tokens and greedy decoding of the benchmark's translation models (#88), with a scripted model. */
class Seq2SeqTest {
    private val config = Seq2SeqConfig(decoderStart = 3, eos = 0, pad = 3, maxLength = 512)
    private val vocab = mapOf("</s>" to 0, "<unk>" to 1, "__ja__" to 2, "<pad>" to 3, "▁a" to 4, "b" to 5, "▁c" to 6)
    private val spm = SentencePiece(
        listOf(Piece("<unk>", 0f, PieceType.UNKNOWN), Piece("▁a", -1f), Piece("b", -1f), Piece("▁c", -1f)),
        ModelType.UNIGRAM,
    )

    /** A model that answers [script] in order, one token per step, and records what it was fed. */
    private class Scripted(private val script: List<Int>, private val size: Int = 7) : Seq2SeqModel {
        val fed = mutableListOf<Int>()
        var source: IntArray? = null
        var closed = false

        override fun start(source: IntArray): Seq2SeqSession {
            this.source = source
            return object : Seq2SeqSession {
                override fun next(token: Int): FloatArray {
                    fed += token
                    val step = fed.size - 1
                    return FloatArray(size).also { logits ->
                        logits[script.getOrElse(step) { 0 }] = 1f
                    }
                }

                override fun close() {
                    closed = true
                }
            }
        }
    }

    @Test
    fun theConfigNamesTheSpecialTokens() {
        val parsed = Seq2SeqConfig.parse(
            """{"decoder_start_token_id": 65000, "eos_token_id": 0, "pad_token_id": 65000, "max_length": 512}""",
        )
        assertEquals(Seq2SeqConfig(65000, 0, 65000, 512), parsed)
        assertEquals(Seq2SeqConfig(2, 2, 2, 256), Seq2SeqConfig.parse("""{"eos_token_id": 2}"""))
    }

    @Test
    fun textBecomesVocabularyIdsAndBack() {
        val tokenizer = Seq2SeqTokenizer(spm, vocab)
        assertArrayEquals(intArrayOf(4, 5, 6), tokenizer.ids("ab c"))
        assertArrayEquals(intArrayOf(4, 1), tokenizer.ids("az"))
        assertEquals("ab c", tokenizer.text(intArrayOf(2, 4, 5, 6, 0)))
    }

    @Test
    fun vocabularyAndAddedTokensAreReadFromTheirJson() {
        assertEquals(mapOf("</s>" to 0, "▁a" to 4), Seq2SeqTokenizer.vocab("""{"</s>": 0, "▁a": 4}"""))
        assertEquals(
            mapOf("__en__" to 128022, "__ja__" to 128046),
            Seq2SeqTokenizer.addedTokens(
                """{"added_tokens": [{"id": 128022, "content": "__en__"}, {"id": 128046, "content": "__ja__"}]}""",
            ),
        )
        assertEquals(emptyMap<String, Int>(), Seq2SeqTokenizer.addedTokens("{}"))
    }

    @Test
    fun marianEndsTheSourceAndM2m100AlsoNamesItsLanguages() {
        assertArrayEquals(intArrayOf(4, 5, 0), Framing.Marian.source(intArrayOf(4, 5), eos = 0))
        assertArrayEquals(intArrayOf(9, 4, 5, 0), Framing.M2M100(9, 2).source(intArrayOf(4, 5), eos = 0))
    }

    @Test
    fun greedyDecodingStopsAtTheEndTokenAndClosesTheSession() {
        val model = Scripted(listOf(4, 5, 0))
        assertArrayEquals(intArrayOf(4, 5), GreedyDecoder.decode(model, intArrayOf(6, 0), config, Framing.Marian))
        assertEquals(listOf(3, 4, 5), model.fed)
        assertTrue(model.closed)
    }

    @Test
    fun m2m100sTargetLanguageIsForcedAfterTheStartToken() {
        val model = Scripted(listOf(6, 4, 0))
        val out = GreedyDecoder.decode(model, intArrayOf(1, 0), config, Framing.M2M100(9, 2))
        assertEquals(listOf(3, 2, 4), model.fed)
        assertArrayEquals(intArrayOf(4), out)
    }

    @Test
    fun thePaddingTokenIsNeverGenerated() {
        val logits = floatArrayOf(0.1f, 0.2f, 0.3f, 0.9f)
        assertEquals(2, GreedyDecoder.argmax(logits, banned = 3))
    }

    @Test
    fun aModelThatNeverEndsIsCutAtAFewTimesTheSourceLength() {
        val out = GreedyDecoder.decode(Scripted(List(500) { 4 }), intArrayOf(5, 0), config, Framing.Marian)
        assertEquals(2 * 3 + 16, out.size)
    }

    @Test
    fun aTranslatorRunsTheWholeWay() {
        val model = Scripted(listOf(6, 4, 0))
        val translator = Seq2SeqTranslator(Seq2SeqTokenizer(spm, vocab), model, config, Framing.Marian)
        assertEquals("c a", translator.translate("ab"))
        assertArrayEquals(intArrayOf(4, 5, 0), model.source)
        assertEquals("", translator.translate("  "))
    }
}
