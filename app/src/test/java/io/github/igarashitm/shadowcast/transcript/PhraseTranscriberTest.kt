package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.debug.RecordingLogger
import io.github.igarashitm.shadowcast.speaker.SpeakerEmbedder
import io.github.igarashitm.shadowcast.speaker.SpeakerLabeling
import io.github.igarashitm.shadowcast.speaker.SpeakerTracker
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PhraseTranscriberTest {
    private class Call(val startMs: Long, val endMs: Long, val padMs: Long, val voicedStartMs: Long) {
        /** Test phrases are voiced from their start, so a later voiced start means lead-in audio was sent first. */
        val leadIn: Boolean get() = voicedStartMs != startMs
    }

    private class FakeRecognizer(private val answer: (Call) -> RecognitionResult) : PhraseRecognizer {
        val calls = mutableListOf<Call>()
        var resets = 0

        override suspend fun recognize(phrase: Phrase, padMs: Long): RecognitionResult {
            val call = Call(phrase.startMs, phrase.endMs, padMs, phrase.voicedStartMs)
            calls += call
            return answer(call)
        }

        override suspend fun reset() {
            resets++
        }
    }

    private val log = RecordingLogger()

    private fun phrase(startMs: Long, endMs: Long): Phrase {
        val samples = ShortArray(((endMs - startMs) * 16).toInt()) { i -> if (i % 2 == 0) 8_000 else -8_000 }
        return Phrase(startMs, endMs, startMs, endMs, samples)
    }

    private fun text(text: String, padMs: Long = 0) = RecognitionResult(text, null, "Final×1", emptyList(), 0, padMs)

    private fun error(error: String, padMs: Long = 0) = RecognitionResult("", error, "Error×1", emptyList(), 0, padMs)

    private fun transcriber(recognizer: PhraseRecognizer, resume: ResumePoint = ResumePoint.START) =
        PhraseTranscriber(recognizer, ModelGate(), resume, log, clock = { 0L })

    @Test
    fun recognizedPhraseBecomesOneSegment() = runTest {
        val recognizer = FakeRecognizer { text("We go to the market every day") }
        val segments = transcriber(recognizer, ResumePoint(0, 4, 20)).transcribe(phrase(1_000, 3_000))

        val segment = segments.single()
        assertEquals(4, segment.index)
        assertEquals(listOf("We", "go", "to", "the", "market", "every", "day"), segment.words.map { it.text })
        assertEquals((20..26).toList(), segment.words.map { it.index })
        assertTrue(segment.words.all { it.startMs in 1_000L..3_000L && it.segmentIndex == 4 })
        assertEquals(3_000, segment.endMs)
        assertEquals(1, recognizer.calls.size)
    }

    @Test
    fun noSpeechIsRetriedWithPadding() = runTest {
        val recognizer = FakeRecognizer { call ->
            if (call.padMs == 0L) error("NO_SPEECH_DETECTED") else text("Thanks for listening today", call.padMs)
        }
        val phrases = transcriber(recognizer)
        val segments = phrases.transcribe(phrase(0, 2_000))

        assertEquals(listOf(0L, PhraseTranscriber.RETRY_PAD_MS), recognizer.calls.map { it.padMs })
        assertEquals(4, segments.single().words.size)
        assertEquals(
            TranscriptionStats(phrases = 2, empty = 0, errors = 0, lastError = "NO_SPEECH_DETECTED"),
            phrases.stats,
        )
        assertTrue(log.lines.any { it.contains("(retry, padded)") })
    }

    @Test
    fun noSpeechTwiceIsRetriedAsPaddedHalves() = runTest {
        val recognizer = FakeRecognizer { call ->
            when {
                call.endMs - call.startMs == 4_000L -> error("NO_SPEECH_DETECTED", call.padMs)
                call.startMs == 0L -> text("first half words", call.padMs)
                else -> text("second half words", call.padMs)
            }
        }
        val segments = transcriber(recognizer, ResumePoint(0, 7, 0)).transcribe(phrase(0, 4_000))

        assertEquals(5, recognizer.calls.size)
        assertEquals(listOf(0L, 400L, 400L, 400L, 0L), recognizer.calls.map { it.padMs })
        assertTrue(log.lines.any { it.contains("(retry 2/2) (lead-in)") })
        assertEquals(listOf(7, 8), segments.map { it.index })
        assertEquals(
            listOf("first", "half", "words", "second", "half", "words"),
            segments.flatMap {
                it.words
            }.map { it.text },
        )
        assertEquals((0..5).toList(), segments.flatMap { it.words }.map { it.index })
        assertTrue(segments[1].startMs >= segments[0].endMs)
    }

    @Test
    fun shortPhraseWithNoSpeechBecomesEmptySegment() = runTest {
        val recognizer = FakeRecognizer { error("NO_SPEECH_DETECTED") }
        val phrases = transcriber(recognizer)
        val segment = phrases.transcribe(phrase(500, 2_500)).single()

        assertEquals(2, recognizer.calls.size)
        assertTrue(segment.words.isEmpty())
        assertEquals(500, segment.startMs)
        assertEquals(2_500, segment.endMs)
        assertEquals(1, phrases.stats.empty)
        assertEquals(0, phrases.stats.errors)
    }

    @Test
    fun busyModelIsRetriedWithNewRecognizer() = runTest {
        var busy = 2
        val recognizer = FakeRecognizer { if (busy-- > 0) error("ErrorResponse BUSY") else text("Back again now") }
        val phrases = transcriber(recognizer)
        val segments = phrases.transcribe(phrase(0, 2_000))

        assertEquals(2, recognizer.resets)
        assertEquals(3, recognizer.calls.size)
        assertEquals(3_000, currentTime)
        assertEquals(3, segments.single().words.size)
        assertEquals(0, phrases.stats.errors)
        assertEquals(2, log.lines.count { it.startsWith("W Model busy") })
    }

    @Test
    fun busyModelGivesUpAfterRetries() = runTest {
        val recognizer = FakeRecognizer { error("ErrorResponse BUSY") }
        val phrases = transcriber(recognizer)
        phrases.transcribe(phrase(0, 2_000))

        assertEquals(PhraseTranscriber.MAX_BUSY_RETRIES * 2, recognizer.resets)
        assertEquals(2, phrases.stats.errors)
    }

    @Test
    fun repeatedErrorsStopTranscription() = runTest {
        val recognizer = FakeRecognizer { error("ErrorResponse PERMISSION_DENIED") }
        val phrases = transcriber(recognizer)
        phrases.transcribe(phrase(0, 2_000))
        try {
            phrases.transcribe(phrase(2_000, 4_000))
            fail("expected to stop")
        } catch (e: TranscriptionException) {
            assertEquals(TranscriptionError.KeepsFailing("ErrorResponse PERMISSION_DENIED"), e.error)
            assertEquals("Speech recognition keeps failing: ErrorResponse PERMISSION_DENIED", e.message)
        }
        assertEquals(3, phrases.stats.errors)
    }

    @Test
    fun successResetsErrorCount() = runTest {
        var fail = true
        val recognizer = FakeRecognizer { if (fail) error("ErrorResponse ENGINE") else text("all good here") }
        val phrases = transcriber(recognizer)
        phrases.transcribe(phrase(0, 2_000))
        fail = false
        phrases.transcribe(phrase(2_000, 4_000))
        fail = true
        phrases.transcribe(phrase(4_000, 6_000))

        assertEquals(4, phrases.stats.errors)
        assertEquals("ErrorResponse ENGINE", phrases.stats.lastError)
    }

    @Test
    fun sparseTextIsRecognizedAgainInHalves() = runTest {
        val recognizer = FakeRecognizer { call ->
            when {
                !call.leadIn && call.endMs - call.startMs == 8_000L -> text("I love it")

                !call.leadIn && call.startMs == 0L -> text(
                    "So this is what we were talking about yesterday before we started",
                )

                else -> text("the show and honestly I have to say that I really love it")
            }
        }
        val segments = transcriber(recognizer).transcribe(phrase(0, 8_000))

        assertEquals(4, recognizer.calls.size)
        assertEquals(2, segments.size)
        assertEquals(25, segments.flatMap { it.words }.size)
        assertTrue(log.lines.any { it.contains("sparse split 0-8000 ms") && it.endsWith("using halves") })
    }

    @Test
    fun sparseTextIsKeptWhenHalvesFindNothingMore() = runTest {
        val recognizer = FakeRecognizer { call ->
            if (!call.leadIn &&
                call.endMs - call.startMs == 12_000L
            ) {
                text("la la")
            } else {
                error("NO_SPEECH_DETECTED", call.padMs)
            }
        }
        val segments = transcriber(recognizer).transcribe(phrase(0, 12_000))

        assertEquals(1, segments.size)
        assertEquals(listOf("la", "la"), segments.single().words.map { it.text })
        assertTrue(log.lines.any { it.endsWith("using whole") })
    }

    private fun progress(vararg points: Pair<Long, Int>) = points.map { (at, count) -> RecognitionProgress(at, count) }

    @Test
    fun noSpeechIsRetriedWithTheAudioBeforeIt() = runTest {
        val recognizer = FakeRecognizer { call ->
            when {
                call.endMs == 3_000L -> text("we were talking about the weather")

                call.startMs == 3_000L -> error("NO_SPEECH_DETECTED", call.padMs)

                else -> RecognitionResult(
                    "about the weather and then we left",
                    null,
                    "Partial×4, Final×1",
                    progress(1_500L to 1, 2_500L to 3, 4_300L to 5, 4_800L to 7),
                    5_000,
                    0,
                )
            }
        }
        val phrases = transcriber(recognizer)
        phrases.transcribe(phrase(0, 3_000))
        val segment = phrases.transcribe(phrase(3_000, 5_000)).single()

        assertEquals(
            listOf(0L to 3_000L, 3_000L to 5_000L, 0L to 5_000L),
            recognizer.calls.map {
                it.startMs to it.endMs
            },
        )
        assertEquals(listOf("and", "then", "we", "left"), segment.words.map { it.text })
        assertTrue(segment.words.all { it.startMs in 3_000L..5_000L })
        assertTrue(log.lines.any { it.contains("(retry, lead-in) 3000-5000 ms") })
        assertTrue(
            log.lines.any {
                it.contains("lead-in 3000 ms before 3000 ms") &&
                    it.contains("stripped 3 words \"about the weather\"") &&
                    it.contains("kept 4 words \"and then we left\"")
            },
        )
    }

    /** Finished texts only, all late: what Gemini Nano sends for a phrase of speech. */
    private fun bursts(text: String, vararg points: Pair<Long, Int>) = RecognitionResult(
        text,
        null,
        "Final×${points.size}",
        progress(*points).map { it.copy(final = true) },
        1_000,
        0,
    )

    @Test
    fun finalTextsInBurstsMoveNoWordsAndTeachNoLag() = runTest {
        val spoken = List(24) { "words" }.joinToString(" ")
        val recognizer = FakeRecognizer { call ->
            if (call.startMs < 20_000) {
                bursts(spoken, 0L to 8, 600L to 14, 750L to 24)
            } else {
                // Partial results with 5 s of music before the second word.
                val progress = progress(200L to 1, 740L to 4, 900L to 9, 1_000L to 15)
                RecognitionResult("yeah " + List(14) { "words" }.joinToString(" "), null, "", progress, 1_000, 0)
            }
        }
        val phrases = transcriber(recognizer)
        val burst = phrases.transcribe(phrase(0, 10_000)).single()
        phrases.transcribe(phrase(10_000, 20_000))

        assertEquals(
            WordTimingEstimator.estimate(spoken, 0, 0, 10_000).words.map { it.second },
            burst.words.map { it.startMs },
        )
        assertTrue(log.lines.none { it.contains("gap before word") })

        phrases.transcribe(phrase(20_000, 30_000))
        assertTrue(log.lines.any { it.contains("gap before word 1") && it.contains("lag ~1200 ms") })
    }

    @Test
    fun finalTextsInBurstsDontDropWordsAfterALeadIn() = runTest {
        val recognizer = FakeRecognizer { call ->
            when {
                call.endMs == 3_000L -> text("we were talking about the weather")
                call.startMs == 3_000L -> error("NO_SPEECH_DETECTED", call.padMs)
                else -> bursts("about the weather and then we left", 0L to 5, 100L to 6, 200L to 7)
            }
        }
        val phrases = transcriber(recognizer)
        phrases.transcribe(phrase(0, 3_000))
        val segment = phrases.transcribe(phrase(3_000, 5_000)).single()

        assertEquals(listOf("and", "then", "we", "left"), segment.words.map { it.text })
        assertTrue(log.lines.any { it.contains("[no timing]") })
    }

    @Test
    fun leadInIsSkippedAfterAGap() = runTest {
        val recognizer = FakeRecognizer { call ->
            if (call.startMs == 0L) text("first phrase here") else error("NO_SPEECH_DETECTED", call.padMs)
        }
        val phrases = transcriber(recognizer)
        phrases.transcribe(phrase(0, 2_000))
        phrases.transcribe(phrase(2_500, 4_500))

        assertEquals(listOf(0L, 0L, 400L), recognizer.calls.map { it.padMs })
        assertTrue(log.lines.none { it.contains("lead-in") })
    }

    @Test
    fun leadInCanBeTurnedOff() = runTest {
        val recognizer = FakeRecognizer { call ->
            if (call.endMs == 2_000L) text("first phrase here") else error("NO_SPEECH_DETECTED", call.padMs)
        }
        val phrases = PhraseTranscriber(recognizer, ModelGate(), ResumePoint.START, log, clock = { 0L }, leadInMs = 0)
        phrases.transcribe(phrase(0, 2_000))
        phrases.transcribe(phrase(2_000, 4_000))

        assertTrue(log.lines.none { it.contains("lead-in") })
    }

    @Test
    fun leadInThatOnlyRepeatsItsAudioFallsBackToPadding() = runTest {
        val recognizer = FakeRecognizer { call ->
            when {
                call.endMs == 3_000L -> text("we were talking about the weather")
                call.startMs == 0L -> text("about the weather")
                call.padMs == 0L -> error("NO_SPEECH_DETECTED")
                else -> text("and then we left", call.padMs)
            }
        }
        val phrases = transcriber(recognizer)
        phrases.transcribe(phrase(0, 3_000))
        val segment = phrases.transcribe(phrase(3_000, 5_000)).single()

        assertEquals(listOf(0L, 0L, 0L, 400L), recognizer.calls.map { it.padMs })
        assertEquals(listOf("and", "then", "we", "left"), segment.words.map { it.text })
        assertTrue(log.lines.any { it.contains("kept 0 words") })
    }

    @Test
    fun uncertainOverlapKeepsAllWordsAndSaysSo() = runTest {
        val recognizer = FakeRecognizer { call ->
            when {
                call.endMs == 3_000L -> text("we talked to the guests for an hour")
                call.startMs == 3_000L -> error("NO_SPEECH_DETECTED", call.padMs)
                else -> text("the show starts now")
            }
        }
        val phrases = transcriber(recognizer)
        phrases.transcribe(phrase(0, 3_000))
        val segment = phrases.transcribe(phrase(3_000, 5_000)).single()

        assertEquals(4, segment.words.size)
        assertTrue(log.lines.any { it.contains("(uncertain overlap with") && it.contains("kept all)") })
    }

    @Test
    fun sparseSecondHalfIsRecognizedWithTheFirstHalfBeforeIt() = runTest {
        val recognizer = FakeRecognizer { call ->
            when {
                !call.leadIn && call.endMs == 8_000L && call.startMs == 0L -> text("I love it")

                !call.leadIn && call.startMs == 0L -> text(
                    "So this is what we were talking about yesterday before we started",
                )

                !call.leadIn -> text("I really love it")

                else -> text("before we started the show and honestly I have to say that I really love it")
            }
        }
        val segments = transcriber(recognizer).transcribe(phrase(0, 8_000))

        assertEquals(4, recognizer.calls.size)
        assertEquals(recognizer.calls[1].endMs, recognizer.calls[2].voicedStartMs)
        assertEquals(0L, recognizer.calls[2].startMs)
        assertTrue(log.lines.any { it.contains("both-choice") && it.endsWith("plain 4 words; using lead-in") })
        assertEquals(
            "the show and honestly I have to say that I really love it",
            segments[1].words.joinToString(" ") { it.text },
        )
        assertTrue(log.lines.any { it.contains("(sparse 2/2) (lead-in)") })
    }

    @Test
    fun noSpeechKeepsTheErrorThroughALeadInRetry() = runTest {
        val recognizer = FakeRecognizer { call ->
            if (call.endMs ==
                3_000L
            ) {
                text("we were talking about the weather")
            } else {
                error("NO_SPEECH_DETECTED", call.padMs)
            }
        }
        val phrases = transcriber(recognizer)
        phrases.transcribe(phrase(0, 3_000))
        val segments = phrases.transcribe(phrase(3_000, 6_000))

        assertTrue(segments.all { it.words.isEmpty() })
        assertTrue(log.lines.none { it.contains("stripped") })
        assertTrue(log.lines.any { it.contains("(retry 1/2) (lead-in)") })
    }

    @Test
    fun secondRetryHalfKeepsWordsWhenNothingWasKnownBeforeIt() = runTest {
        val recognizer = FakeRecognizer { call ->
            if (call.leadIn) text("Let's go!") else error("NO_SPEECH_DETECTED", call.padMs)
        }
        val segments = transcriber(recognizer).transcribe(phrase(0, 4_000))

        assertEquals(5, recognizer.calls.size)
        assertEquals(listOf("Let's", "go!"), segments[1].words.map { it.text })
        assertTrue(segments[1].words.all { it.startMs >= segments[1].startMs && it.startMs >= segments[0].endMs })
        assertTrue(log.lines.any { it.contains("(no known words before it)") })
    }

    private fun salvaged(text: String, progress: List<RecognitionProgress>, processingMs: Long) =
        RecognitionResult(text, null, "Partial×3, Error×1", progress, processingMs, 0, salvaged = true)

    @Test
    fun bothChoiceKeepsPlainOnATie() = runTest {
        val recognizer = FakeRecognizer { call ->
            when {
                !call.leadIn && call.endMs - call.startMs == 8_000L -> text("I love it")

                !call.leadIn && call.startMs == 0L -> text(
                    "So this is what we were talking about yesterday before we started",
                )

                call.leadIn -> text("before we started the show and honestly I have to say that I really love it")

                else -> text("the show and honestly I have to say that I really love it")
            }
        }
        val segments = transcriber(recognizer).transcribe(phrase(0, 8_000))

        assertEquals(
            "the show and honestly I have to say that I really love it",
            segments[1].words.joinToString(" ") {
                it.text
            },
        )
        assertTrue(log.lines.any { it.contains("lead-in 13 words, plain 13 words; using plain") })
    }

    @Test
    fun theRestAfterAKeptPartialIsRecognizedAgain() = runTest {
        val recognizer = FakeRecognizer { call ->
            if (call.leadIn) {
                text("surname right no one can say it")
            } else {
                salvaged("You got my surname right", progress(1_300L to 1, 1_800L to 3, 2_400L to 5), 2_500)
            }
        }
        val segments = transcriber(recognizer).transcribe(phrase(0, 2_500))

        assertEquals(listOf(0L to 2_500L, 0L to 2_500L), recognizer.calls.map { it.startMs to it.endMs })
        assertEquals(1_200L, recognizer.calls[1].voicedStartMs)
        assertEquals(2, segments.size)
        assertEquals("You got my surname right", segments[0].words.joinToString(" ") { it.text })
        assertEquals(1_200L, segments[0].endMs)
        assertEquals("no one can say it", segments[1].words.joinToString(" ") { it.text })
        assertTrue(segments[1].words.all { it.startMs >= 1_200L })
        assertTrue(log.lines.any { it.contains("lead-in 1200 ms before 1200 ms (remainder)") })
    }

    @Test
    fun aMissedHeadIsRecognizedAgainWithTheAudioBeforeIt() = runTest {
        val recognizer = FakeRecognizer { call ->
            when {
                call.endMs == 3_000L -> text("we were talking about the weather")

                call.leadIn -> text("the weather so anyway")

                else -> RecognitionResult(
                    "and then we all left the house quietly",
                    null,
                    "Partial×3, Final×1",
                    progress(3_400L to 1, 3_600L to 2, 3_800L to 4),
                    4_000,
                    0,
                )
            }
        }
        val phrases = transcriber(recognizer)
        phrases.transcribe(phrase(0, 3_000))
        val segments = phrases.transcribe(phrase(3_000, 7_000))

        assertEquals(2, segments.size)
        assertEquals("so anyway", segments[0].words.joinToString(" ") { it.text })
        assertEquals(3_000L, segments[0].startMs.coerceAtMost(3_000L))
        assertEquals(5_200L, segments[0].endMs)
        assertEquals("and then we all left the house quietly", segments[1].words.joinToString(" ") { it.text })
        assertTrue(segments[1].words.first().startMs >= 5_200L)
        assertTrue(log.lines.any { it.contains("(head)") && it.contains("kept 2 words \"so anyway\"") })
    }

    @Test
    fun noHeadRetryWithoutAudioBeforeThePhrase() = runTest {
        val recognizer = FakeRecognizer {
            RecognitionResult(
                "and then we all left the house quietly",
                null,
                "Partial×3",
                progress(3_400L to 1, 3_600L to 2, 3_800L to 4),
                4_000,
                0,
            )
        }
        transcriber(recognizer).transcribe(phrase(3_000, 7_000))

        assertEquals(1, recognizer.calls.size)
    }

    @Test
    fun recoveryThatFindsNothingLeavesThePhraseAlone() = runTest {
        val recognizer = FakeRecognizer { call ->
            when {
                call.endMs == 3_000L -> text("we were talking about the weather")

                call.leadIn -> error("NO_SPEECH_DETECTED")

                else -> salvaged(
                    "and then we all left the house quietly",
                    progress(3_400L to 1, 3_600L to 2, 3_800L to 4),
                    4_000,
                )
            }
        }
        val phrases = transcriber(recognizer)
        phrases.transcribe(phrase(0, 3_000))
        val segments = phrases.transcribe(phrase(3_000, 7_000))

        assertEquals(1, segments.size)
        assertEquals(8, segments.single().words.size)
        assertEquals(7_000L, segments.single().endMs)
        assertEquals(4, recognizer.calls.size)
        assertTrue(log.lines.any { it.contains("(head)") })
        assertTrue(log.lines.any { it.contains("(remainder)") })
    }

    private val invalid = "ErrorResponse INVALID_REQUEST"

    private fun rejecting(vararg ranges: LongRange) = FakeRecognizer { call ->
        if (ranges.any { call.voicedStartMs in it }) error(invalid, call.padMs) else text("all good here", call.padMs)
    }

    @Test
    fun aRejectedPieceBecomesAGapOnceALaterPhraseWorks() = runTest {
        val recognizer = rejecting(2_000L..3_999L)
        val phrases = transcriber(recognizer)
        assertEquals(1, phrases.transcribe(phrase(0, 2_000)).size)
        assertEquals("held back", emptyList<TranscriptSegment>(), phrases.transcribe(phrase(2_000, 6_000)))
        assertEquals("a retry with a new recognizer, then one with other audio", 4, recognizer.calls.size)
        assertTrue(recognizer.calls.last().leadIn)
        assertEquals("no waiting", 0L, currentTime)

        val segments = phrases.transcribe(phrase(6_000, 8_000))
        assertEquals(listOf(1, 2), segments.map { it.index })
        assertTrue(segments[0].words.isEmpty())
        assertEquals(2_000L to 6_000L, segments[0].startMs to segments[0].endMs)
        assertEquals(listOf(3, 4, 5), segments[1].words.map { it.index })
        assertEquals(emptyList<TranscriptSegment>(), phrases.finish())
    }

    @Test
    fun aRejectedPieceThatWorksWithANewRecognizerIsKept() = runTest {
        var broken = true
        val recognizer = object : PhraseRecognizer {
            override suspend fun recognize(phrase: Phrase, padMs: Long) =
                if (broken) error(invalid) else text("Back again now")

            override suspend fun reset() {
                broken = false
            }
        }
        val phrases = transcriber(recognizer)
        assertEquals(3, phrases.transcribe(phrase(0, 2_000)).single().words.size)
        assertEquals(0L, currentTime)
        assertEquals(0, phrases.stats.errors)
    }

    @Test
    fun aRecognizerIsReplacedAfterARejectionSoTheNextPhraseIsntRejectedToo() = runTest {
        var broken = false
        val recognizer = object : PhraseRecognizer {
            override suspend fun recognize(phrase: Phrase, padMs: Long): RecognitionResult {
                if (phrase.voicedStartMs == 0L) broken = true
                return if (broken) error(invalid) else text("all good here")
            }

            override suspend fun reset() {
                broken = false
            }
        }
        val phrases = transcriber(recognizer)
        phrases.transcribe(phrase(0, 2_000))
        val segments = phrases.transcribe(phrase(2_000, 4_000))
        assertEquals(listOf(0, 3), segments.map { it.words.size })
    }

    @Test
    fun aSparsePhraseKeepsItsWordsWhenItsHalvesFail() = runTest {
        for (failure in listOf(invalid, "ErrorResponse ENGINE", "ErrorResponse BUSY")) {
            val recognizer = FakeRecognizer { call ->
                if (!call.leadIn && call.endMs - call.startMs == 12_000L) text("la la") else error(failure, call.padMs)
            }
            val segment = transcriber(recognizer).transcribe(phrase(0, 12_000)).single()
            assertEquals(failure, listOf("la", "la"), segment.words.map { it.text })
            assertEquals(12_000L, segment.endMs)
        }
    }

    @Test
    fun aSparsePhraseKeepsItsWordsWhenOnlyOneHalfFails() = runTest {
        val recognizer = FakeRecognizer { call ->
            when {
                !call.leadIn && call.endMs - call.startMs == 8_000L -> text("I love it")
                call.startMs == 0L && !call.leadIn -> text("So this is what we were talking about yesterday")
                else -> error(invalid, call.padMs)
            }
        }
        val segment = transcriber(recognizer).transcribe(phrase(0, 8_000)).single()
        assertEquals("I love it", segment.words.joinToString(" ") { it.text })
    }

    @Test
    fun anEngineGoneWhileImprovingAPhraseStopsAtTheNextOne() = runTest {
        val recognizer = FakeRecognizer { call ->
            if (!call.leadIn && call.startMs == 0L &&
                call.endMs == 12_000L
            ) {
                text("la la")
            } else {
                error("ErrorResponse ENGINE")
            }
        }
        val phrases = transcriber(recognizer)
        assertEquals(2, phrases.transcribe(phrase(0, 12_000)).single().words.size)
        try {
            phrases.transcribe(phrase(12_000, 14_000))
            fail("expected to stop")
        } catch (e: TranscriptionException) {
            assertEquals(TranscriptionError.KeepsFailing("ErrorResponse ENGINE"), e.error)
        }
    }

    @Test
    fun aRejectedFirstOrLastPhraseIsAGap() = runTest {
        val phrases = transcriber(rejecting(0L..1_999L, 4_000L..5_999L))
        assertEquals(emptyList<TranscriptSegment>(), phrases.transcribe(phrase(0, 2_000)))
        assertEquals(listOf(0, 3), phrases.transcribe(phrase(2_000, 4_000)).map { it.words.size })
        assertEquals(emptyList<TranscriptSegment>(), phrases.transcribe(phrase(4_000, 6_000)))
        val last = phrases.finish().single()
        assertEquals(2, last.index)
        assertEquals(4_000L to 6_000L, last.startMs to last.endMs)
    }

    /** Feeds [phrases] two-second phrases until it stops; returns how many it took and what it returned. */
    private suspend fun untilStopped(phrases: PhraseTranscriber, from: Int = 0): Pair<Int, List<TranscriptSegment>> {
        val segments = mutableListOf<TranscriptSegment>()
        for (i in from until 100) {
            try {
                segments += phrases.transcribe(phrase(i * 2_000L, (i + 1) * 2_000L))
            } catch (e: TranscriptionException) {
                assertEquals(TranscriptionError.KeepsFailing(invalid), e.error)
                return i + 1 - from to segments
            }
        }
        throw AssertionError("never stopped")
    }

    @Test
    fun rejectingEverythingStopsWithoutSavingGaps() = runTest {
        val (count, segments) = untilStopped(transcriber(FakeRecognizer { error(invalid) }))
        assertEquals(PhraseTranscriber.MAX_REJECTED, count)
        assertEquals(emptyList<TranscriptSegment>(), segments)

        val afterWorking = untilStopped(transcriber(rejecting(2_000L..Long.MAX_VALUE)))
        assertEquals(PhraseTranscriber.MAX_REJECTED_AFTER_WORKING + 1, afterWorking.first)
        assertEquals("only the good phrase", 1, afterWorking.second.size)
    }

    @Test
    fun aShortEpisodeRejectedAsAWholeIsNotComplete() = runTest {
        val phrases = transcriber(FakeRecognizer { error(invalid) })
        phrases.transcribe(phrase(0, 2_000))
        try {
            phrases.finish()
            fail("expected to stop")
        } catch (e: TranscriptionException) {
            assertEquals(TranscriptionError.KeepsFailing(invalid), e.error)
        }
    }

    @Test
    fun resumingGoesPastPiecesThatAreRejectedAgain() = runTest {
        val resume = ResumePoint(4_000, 2, 6)
        val phrases = transcriber(rejecting(4_000L..9_999L), resume)
        for (start in listOf(4_000L, 6_000L, 8_000L)) {
            assertEquals(emptyList<TranscriptSegment>(), phrases.transcribe(phrase(start, start + 2_000)))
        }
        val segments = phrases.transcribe(phrase(10_000, 12_000))
        assertEquals(listOf(2, 3, 4, 5), segments.map { it.index })
        assertEquals(listOf(6, 7, 8), segments.last().words.map { it.index })

        val ending = transcriber(rejecting(4_000L..9_999L), resume)
        ending.transcribe(phrase(4_000, 6_000))
        assertEquals("the end of the episode", 1, ending.finish().size)
    }

    private class FakeEmbedder : SpeakerEmbedder {
        override fun embed(samples: ShortArray): FloatArray? = if (samples.isEmpty()) null else floatArrayOf(1f, 0f)

        override fun close() = Unit
    }

    @Test
    fun labelsSpeakersWhenAsked() = runTest {
        val labeling = SpeakerLabeling(FakeEmbedder(), SpeakerTracker())
        val recognizer = FakeRecognizer { text("Hello and welcome back everyone") }
        val phrases =
            PhraseTranscriber(recognizer, ModelGate(), ResumePoint.START, log, clock = { 0L }, speakers = labeling)

        assertEquals("Speaker 1", phrases.transcribe(phrase(0, 2_000)).single().speaker)
        assertEquals("Speaker 1", phrases.transcribe(phrase(2_000, 4_000)).single().speaker)
        assertTrue(log.lines.any { it.startsWith("I   speaker 1 of 1") })
    }
}
