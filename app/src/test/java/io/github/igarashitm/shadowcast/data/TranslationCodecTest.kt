package io.github.igarashitm.shadowcast.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TranslationCodecTest {
    @Test
    fun roundTripsAndLaterLinesWin() {
        val lines = sequenceOf(
            TranslationCodec.encode(3, "おはよう"),
            "",
            TranslationCodec.encode(5, "\"引用\"\nと改行"),
            TranslationCodec.encode(3, "おはようございます"),
        )
        assertEquals(mapOf(3 to "おはようございます", 5 to "\"引用\"\nと改行"), TranslationCodec.decode(lines))
    }

    @Test
    fun stopsAtTruncatedLine() {
        val lines = sequenceOf(TranslationCodec.encode(1, "a"), "{\"i\":2,\"t\":\"b", TranslationCodec.encode(3, "c"))
        assertEquals(mapOf(1 to "a"), TranslationCodec.decode(lines))
    }

    @Test
    fun translationsMadeBeforeTheCleanupAreRedone() {
        val lines = sequenceOf(
            "{\"i\":1,\"t\":\"好き\"}",
            TranslationCodec.encode(1, "old", version = 1),
            TranslationCodec.encode(2, "新しい"),
        )
        assertEquals("only the current version", mapOf(2 to "新しい"), TranslationCodec.decode(lines))
    }
}
