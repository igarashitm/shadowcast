package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.asr.ParakeetTranscriber
import io.github.igarashitm.shadowcast.transcript.PublisherTranscript
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import io.github.igarashitm.shadowcast.transcript.WordTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookupAudioTest {
    private val words = listOf(
        TranscriptWord(0, "I", 1_000, 0),
        TranscriptWord(1, "scheduled", 1_200, 0),
        TranscriptWord(2, "it", 1_800, 0),
        TranscriptWord(3, "today.", 2_000, 0),
    )
    private val segments =
        listOf(TranscriptSegment(0, 1_000, 2_600, words), TranscriptSegment(1, 3_000, 5_000, emptyList()))

    @Test
    fun aWordPlaysFromItsStartToTheNextWordsWithPadding() {
        assertEquals(1_100L..1_900L, clip(listOf(words[1]), segments))
        assertEquals(1_100L..2_100L, clip(words.subList(1, 3), segments))
        assertEquals(
            "the last word runs to its phrase's end",
            1_900L..2_700L,
            clip(listOf(words[3]), segments),
        )
        assertEquals(
            0L..1_300L,
            clip(
                listOf(TranscriptWord(0, "Hi", 50, 0), TranscriptWord(1, "there", 1_200, 0)).take(1),
                listOf(
                    TranscriptSegment(
                        0,
                        0,
                        3_000,
                        listOf(TranscriptWord(0, "Hi", 50, 0), TranscriptWord(1, "there", 1_200, 0)),
                    ),
                ),
            ),
        )
        assertNull(clip(emptyList(), segments))
        val long = clip(listOf(TranscriptWord(9, "x", 10_000, 7)), segments)
        assertEquals(9_900L..17_900L, long)
    }

    private fun clip(words: List<TranscriptWord>, segments: List<TranscriptSegment>) =
        LookupAudio.clip(words, segments, WordTimes.MEASURED)

    /** [count] words a second apart from [startMs], with the segment ending a second after the last. */
    private fun phrase(index: Int, firstWord: Int, startMs: Long, count: Int) = TranscriptSegment(
        index,
        startMs,
        startMs + count * 1_000L,
        List(count) { TranscriptWord(firstWord + it, "w$it", startMs + it * 1_000L, index) },
    )

    private fun estimated(segments: List<TranscriptSegment>, words: IntRange) =
        LookupAudio.clip(segments.flatMap { it.words }.slice(words), segments, WordTimes.ESTIMATED)

    @Test
    fun anEstimatedWordPlaysItsWholePhrase() {
        val segments = listOf(phrase(0, 0, 0, 3), phrase(1, 3, 4_000, 8))
        for (word in 3..10) assertEquals(3_900L..12_100L, estimated(segments, word..word))
        assertEquals("not before the audio", 0L..3_100L, estimated(segments, 1..1))
    }

    @Test
    fun anEstimatedWordInALongPhrasePlaysTheAudioAroundIt() {
        val segments = listOf(phrase(0, 0, 10_000, 20))
        assertEquals("near the start", 10_000L..18_000L, estimated(segments, 1..1))
        assertEquals("in the middle", 16_500L..24_500L, estimated(segments, 10..10))
        assertEquals("near the end", 22_000L..30_000L, estimated(segments, 18..18))
        assertEquals("longer than a clip: from its start", 14_000L..22_000L, estimated(segments, 4..15))
    }

    @Test
    fun anEstimatedSelectionAcrossPhrasesPlaysThoseItCovers() {
        val short = listOf(phrase(0, 0, 1_000, 3), phrase(1, 3, 5_000, 3))
        assertEquals(900L..8_100L, estimated(short, 2..3))
        val long = listOf(phrase(0, 0, 0, 10), phrase(1, 10, 11_000, 10))
        assertEquals(6_500L..14_500L, estimated(long, 9..10))
    }

    @Test
    fun onlyParakeetMeasuresWordStarts() {
        for (model in listOf(AsrModels.PARAKEET_LARGE, AsrModels.PARAKEET_SMALL)) {
            assertEquals(WordTimes.MEASURED, WordTimes.of(ParakeetTranscriber.label(model)))
        }
        val others = PublisherTranscript.Format.entries.map(PublisherTranscript::engine) +
            listOf(PublisherTranscript.TIMED_ON_DEVICE, "ML Kit Basic", "ML Kit Advanced (Gemini Nano)", null)
        for (engine in others) assertEquals(engine, WordTimes.ESTIMATED, WordTimes.of(engine))
    }

    @Test
    fun aStandardVoiceIsForOneOrTwoWords() {
        assertTrue(LookupAudio.speakable(1))
        assertTrue(LookupAudio.speakable(2))
        assertFalse(LookupAudio.speakable(3))
        assertFalse(LookupAudio.speakable(0))
    }

    @Test
    fun theFirstLookupOffersThePackItWouldUse() {
        assertEquals("en-en", DictionaryOffer.packFor("en", "en", emptySet())?.id)
        assertEquals("ja-en", DictionaryOffer.packFor("ja", "en", emptySet())?.id)
        assertEquals("ja-ja", DictionaryOffer.packFor("ja", "ja", emptySet())?.id)
        assertNull(DictionaryOffer.packFor("en", "en", setOf("en-en")))
        assertEquals(
            "a translated entry doesn't stand in for a bilingual dictionary",
            "ja-en",
            DictionaryOffer.packFor("ja", "en", setOf("ja-ja"))?.id,
        )
        assertEquals("en-ja", DictionaryOffer.packFor("en", "ja", setOf("en-en"))?.id)
        assertEquals("en-ja", DictionaryOffer.packFor("en", "ja", emptySet())?.id)
        assertNull(DictionaryOffer.packFor("en", "ja", setOf("en-ja")))
        assertNull(DictionaryOffer.packFor("ja", "en", setOf("ja-en", "ja-ja")))
    }

    @Test
    fun choosingALookupLanguageOffersEachMissingBilingualPackOnce() {
        fun offered(
            answer: String,
            content: List<String>,
            installed: Set<String> = emptySet(),
            declined: Set<String> = emptySet(),
        ) = DictionaryOffer.packsForChoice(answer, content, installed, declined).map { it.id }
        assertEquals(listOf("en-ja"), offered("ja", listOf("en")))
        assertEquals(
            "the English pack's translations don't count",
            listOf("en-ja"),
            offered("ja", listOf("en"), setOf("en-en")),
        )
        assertEquals("a library in both languages", listOf("en-ja"), offered("ja", listOf("en", "ja", "en")))
        assertEquals(listOf("ja-en"), offered("en", listOf("ja", "en"), setOf("ja-ja")))
        assertEquals("already installed", emptyList<String>(), offered("ja", listOf("en"), setOf("en-ja")))
        assertEquals(
            "declined with Not now",
            emptyList<String>(),
            offered("ja", listOf("en"), declined = setOf("en-ja")),
        )
        assertEquals("same language: the card offers that one", emptyList<String>(), offered("en", listOf("en")))
        assertEquals("no pack for the pair", emptyList<String>(), offered("ko", listOf("en")))
        assertEquals("nothing in the library", emptyList<String>(), offered("ja", emptyList()))
        assertNull(DictionaryOffer.packFor("ko", "ko", emptySet()))
    }
}
