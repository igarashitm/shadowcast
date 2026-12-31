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
    fun anEstimatedWordPlaysAWindowThatLooksForward() {
        val segments = listOf(phrase(0, 0, 0, 3), phrase(1, 3, 10_000, 12))
        assertEquals("in the middle", 13_500L..17_500L, estimated(segments, 7..7))
        assertEquals("not before its phrase", 10_000L..14_000L, estimated(segments, 3..3))
        assertEquals("still 4 s at the phrase's end", 18_000L..22_000L, estimated(segments, 14..14))
        assertEquals("a phrase shorter than the window plays whole", 0L..3_000L, estimated(segments, 1..1))
    }

    @Test
    fun aLongEstimatedSelectionPlaysWholeUpToTheLongestClip() {
        val segments = listOf(phrase(0, 0, 10_000, 20))
        assertEquals("6 words of a second", 11_500L..18_100L, estimated(segments, 2..7))
        assertEquals("more than a clip", 13_500L..21_500L, estimated(segments, 4..15))
        val two = listOf(phrase(0, 0, 0, 10), phrase(1, 10, 11_000, 10))
        assertEquals("across phrases", 7_500L..13_100L, estimated(two, 8..11))
    }

    @Test
    fun aSearchHasThePhrasesOfTheSelectionAndAFewWordsAroundThem() {
        val segments = listOf(phrase(0, 0, 0, 10), phrase(1, 10, 11_000, 3), phrase(2, 13, 15_000, 3))
        val words = segments.flatMap { it.words }
        val one = LookupAudio.search(11..11, words, segments, "en")!!
        assertEquals(listOf("w6", "w7", "w8", "w9", "w0", "w1", "w2", "w0", "w1", "w2"), one.words)
        assertEquals(5..5, one.selected)
        assertEquals(4..6, one.phrase)
        assertEquals("from the end of the phrase before", 10_000L..14_000L, one.fromMs..one.toMs)
        assertEquals(12_000L, one.estimatedMs)
        val across = LookupAudio.search(12..13, words, segments, "en")!!
        assertEquals(10_000L..18_000L, across.fromMs..across.toMs)
        assertEquals(4..9, across.phrase)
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
