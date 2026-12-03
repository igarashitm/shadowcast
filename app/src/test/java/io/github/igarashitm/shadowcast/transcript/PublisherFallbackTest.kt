package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.transcript.PublisherFallback.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublisherFallbackTest {
    @Test
    fun withoutARecognizerATimedTranscriptKeepsThePublishersTimings() {
        assertEquals(
            Outcome.PUBLISHER_TIMINGS,
            PublisherFallback.decide(timed = true, recognizerAvailable = false, failed = false),
        )
        assertEquals(
            Outcome.PUBLISHER_TIMINGS,
            PublisherFallback.decide(timed = true, recognizerAvailable = false, failed = true),
        )
    }

    @Test
    fun withoutARecognizerAnUntimedTranscriptIsTextOnly() {
        assertEquals(
            Outcome.TEXT_ONLY,
            PublisherFallback.decide(timed = false, recognizerAvailable = false, failed = false),
        )
        assertEquals(
            Outcome.TEXT_ONLY,
            PublisherFallback.decide(timed = false, recognizerAvailable = false, failed = true),
        )
    }

    @Test
    fun onlyAFailureWithARecognizerIsAnError() {
        assertEquals(Outcome.FAILED, PublisherFallback.decide(timed = true, recognizerAvailable = true, failed = true))
        assertEquals(Outcome.FAILED, PublisherFallback.decide(timed = false, recognizerAvailable = true, failed = true))
    }

    @Test
    fun withARecognizerThatWorkedNothingFallsBack() {
        assertEquals(
            Outcome.LINED_UP,
            PublisherFallback.decide(timed = true, recognizerAvailable = true, failed = false),
        )
        assertEquals(
            Outcome.LINED_UP,
            PublisherFallback.decide(timed = false, recognizerAvailable = true, failed = false),
        )
    }

    @Test
    fun noRecognizerMeansNothingCanRecognizeTheLanguage() {
        assertTrue(PublisherFallback.meansNoRecognizer(TranscriptionError.RecognizerUnavailable("Basic: unavailable")))
        assertTrue(PublisherFallback.meansNoRecognizer(TranscriptionError.NoEngine("ko")))
        assertFalse(PublisherFallback.meansNoRecognizer(TranscriptionError.RecognizerLost("Basic", "downloading")))
        assertFalse(PublisherFallback.meansNoRecognizer(TranscriptionError.KeepsFailing("timeout")))
        assertFalse(
            PublisherFallback.meansNoRecognizer(TranscriptionError.SpeechModelDownloadFailed("Basic", "offline")),
        )
        assertFalse(PublisherFallback.meansNoRecognizer(TranscriptionError.ModelLoadFailed("Parakeet", "oom")))
    }

    @Test
    fun textOnlySegmentsAreSentencesWithTheParagraphsSpeakerAndNoTimes() {
        val segments = PublisherFallback.textOnly(
            listOf(
                TranscriptParagraph("Linda", "Welcome back. Today it's a piece of cake!"),
                TranscriptParagraph(null, "No end punctuation here"),
            ),
            Languages.ENGLISH,
        )
        assertEquals(
            listOf("Welcome back.", "Today it's a piece of cake!", "No end punctuation here"),
            segments.map { s ->
                s.words.joinToString(" ") { it.text }
            },
        )
        assertEquals(listOf("Linda", "Linda", null), segments.map { it.speaker })
        assertEquals(listOf(0, 1, 2), segments.map { it.index })
        val words = segments.flatMap { it.words }
        assertEquals(words.indices.toList(), words.map { it.index })
        assertEquals(segments.flatMap { s -> s.words.map { s.index } }, words.map { it.segmentIndex })
        assertTrue(segments.all { it.startMs == 0L && it.endMs == 0L } && words.all { it.startMs == 0L })
    }

    @Test
    fun textOnlyKeepsAQuotationInOneSentence() {
        val segments = PublisherFallback.textOnly(
            listOf(TranscriptParagraph(null, "彼は「本当に。嘘です」と言った。次です。")),
            Languages.JAPANESE,
        )
        assertEquals(2, segments.size)
    }

    @Test
    fun textOnlyOfNothingIsEmpty() {
        assertEquals(
            emptyList<TranscriptSegment>(),
            PublisherFallback.textOnly(listOf(TranscriptParagraph("A", "  ")), Languages.ENGLISH),
        )
    }
}
