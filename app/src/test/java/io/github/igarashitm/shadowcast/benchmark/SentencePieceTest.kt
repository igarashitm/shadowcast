package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.benchmark.SentencePiece.ModelType
import io.github.igarashitm.shadowcast.benchmark.SentencePiece.Piece
import io.github.igarashitm.shadowcast.benchmark.SentencePiece.PieceType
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
        val bytes = SentencePieceFixture.model(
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
}
