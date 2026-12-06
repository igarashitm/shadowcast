package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.benchmark.SentencePiece.ModelType
import io.github.igarashitm.shadowcast.benchmark.SentencePiece.Piece
import io.github.igarashitm.shadowcast.benchmark.SentencePiece.PieceType
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The plain-Kotlin SentencePiece tokenizer (#88), on small synthetic models. */
class SentencePieceTest {
    private val unigram = SentencePiece(
        listOf(
            Piece("<unk>", 0f, PieceType.UNKNOWN),
            Piece("</s>", 0f, PieceType.CONTROL),
            Piece("▁", -2f),
            Piece("▁a", -1f),
            Piece("▁ab", -5f),
            Piece("b", -1f),
            Piece("c", -1f),
            Piece("▁c", -1.5f),
        ),
        ModelType.UNIGRAM,
    )

    @Test
    fun unigramPicksTheBestScoringSplit() {
        assertEquals(listOf("▁a", "b"), unigram.encode("ab"))
        assertEquals(listOf("▁a", "b", "▁c"), unigram.encode("ab c"))
    }

    @Test
    fun aCharacterNoPieceCoversStaysAsItself() {
        assertEquals(listOf("▁a", "z", "b"), unigram.encode("azb"))
        assertEquals(false, unigram.contains("z"))
    }

    @Test
    fun textIsNormalizedLikeTheModelsNormalizer() {
        assertEquals("▁ab▁c", unigram.normalize("  ａｂ \n c "))
        assertEquals(emptyList<String>(), unigram.encode("   "))
    }

    @Test
    fun bpeMergesTheBestScoringPairFirst() {
        val bpe = SentencePiece(
            listOf(
                Piece("<unk>", 0f, PieceType.UNKNOWN),
                Piece("▁t", -1f),
                Piece("he", -2f),
                Piece("▁the", -3f),
                Piece("▁th", -4f),
            ),
            ModelType.BPE,
        )
        assertEquals(listOf("▁the"), bpe.encode("the"))
        assertEquals(listOf("▁t", "o"), bpe.encode("to"))
    }

    @Test
    fun piecesJoinBackIntoText() {
        assertEquals("ab c", SentencePiece.detokenize(listOf("▁a", "b", "▁c")))
        assertEquals("これは猫", SentencePiece.detokenize(listOf("▁これは", "猫")))
    }

    @Test
    fun aModelFileIsReadWithItsTypeAndPieces() {
        val bytes = model(
            pieces = listOf(Triple("<unk>", 0f, 2), Triple("▁hi", -1.25f, 1), Triple("!", -3f, 1)),
            modelType = 2,
            dummyPrefix = false,
        )
        val spm = SentencePiece.parse(bytes)
        assertEquals(ModelType.BPE, spm.type)
        assertEquals(Piece("▁hi", -1.25f, PieceType.NORMAL), spm.pieces[1])
        assertEquals(PieceType.UNKNOWN, spm.pieces[0].type)
        assertEquals("hi", spm.normalize("hi"))
    }

    @Test
    fun aFileThatIsNoModelIsRejected() {
        val failed = runCatching { SentencePiece.parse(byteArrayOf(0x0f, 1, 2)) }
        assertTrue(failed.isFailure)
    }

    /** A SentencePiece ModelProto: pieces (text, score, type), trainer spec's model type, normalizer's dummy prefix. */
    private fun model(pieces: List<Triple<String, Float, Int>>, modelType: Int, dummyPrefix: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        for ((text, score, type) in pieces) {
            val piece = ByteArrayOutputStream()
            piece.bytesField(1, text.toByteArray())
            piece.write(2 shl 3 or 5)
            val bits = score.toRawBits()
            for (i in 0 until 4) piece.write((bits ushr (8 * i)) and 0xff)
            piece.varintField(3, type.toLong())
            out.bytesField(1, piece.toByteArray())
        }
        out.bytesField(2, ByteArrayOutputStream().apply { varintField(3, modelType.toLong()) }.toByteArray())
        out.bytesField(
            3,
            ByteArrayOutputStream().apply {
                bytesField(1, "nmt_nfkc".toByteArray())
                varintField(3, if (dummyPrefix) 1 else 0)
            }.toByteArray(),
        )
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.varint(value: Long) {
        var v = value
        while (v >= 0x80) {
            write(((v and 0x7f) or 0x80).toInt())
            v = v ushr 7
        }
        write(v.toInt())
    }

    private fun ByteArrayOutputStream.varintField(field: Int, value: Long) {
        varint((field shl 3).toLong())
        varint(value)
    }

    private fun ByteArrayOutputStream.bytesField(field: Int, bytes: ByteArray) {
        varint((field shl 3 or 2).toLong())
        varint(bytes.size.toLong())
        write(bytes)
    }
}
