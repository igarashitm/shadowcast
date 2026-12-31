package io.github.igarashitm.shadowcast.ai

import io.github.igarashitm.shadowcast.ai.SentencePiece.ModelType
import io.github.igarashitm.shadowcast.ai.SentencePiece.Piece
import io.github.igarashitm.shadowcast.ai.SentencePiece.PieceType
import io.github.igarashitm.shadowcast.benchmark.SentencePieceFixture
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
    fun aVerbatimModelKeepsLineBreaksAndWritesUnknownCharactersAsBytes() {
        val bytes = (0..255).map { Piece("<0x%02X>".format(it), 0f, PieceType.BYTE) }
        val words = listOf("Hi", "▁", "▁you", "。").map { Piece(it, -1f) }
        val spm = SentencePiece(
            listOf(Piece("<unk>", 0f, PieceType.UNKNOWN), Piece("</s>", 0f, PieceType.CONTROL)) + bytes + words,
            ModelType.UNIGRAM,
            addDummyPrefix = false,
            verbatim = true,
        )
        val text = "Hi\n\nHi  you é。"
        val ids = spm.ids(text)
        val hi = spm.id("Hi")
        val newline = spm.id("<0x0A>")
        assertEquals(listOf(hi, newline, newline, hi, spm.id("▁"), spm.id("▁you"), spm.id("▁")), ids.take(7).toList())
        assertEquals(listOf("<0xC3>", "<0xA9>", "。").map(spm::id), ids.drop(7).toList())
        assertEquals(text, spm.decode(ids + spm.id("</s>")))
    }

    @Test
    fun catsPromptIsItsChatTemplate() {
        val names = listOf("<unk>", "</s>", "<|assistant|>", "<|user|>")
        val spm = SentencePiece(
            names.map { Piece(it, 0f, if (it == "<unk>") PieceType.UNKNOWN else PieceType.CONTROL) } +
                Piece(CatPrompt.INSTRUCTION.replace(" ", "▁"), -1f) + Piece("Hello", -1f),
            ModelType.UNIGRAM,
            addDummyPrefix = false,
            verbatim = true,
        )
        assertEquals(listOf(3, 4, 5, 1, 2), CatPrompt(spm).ids("Hello").toList())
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
