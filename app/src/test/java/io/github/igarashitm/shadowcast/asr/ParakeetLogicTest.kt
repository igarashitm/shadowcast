package io.github.igarashitm.shadowcast.asr

import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.debug.Logger
import io.github.igarashitm.shadowcast.settings.migratedEngine
import io.github.igarashitm.shadowcast.transcript.NameCorrector
import io.github.igarashitm.shadowcast.transcript.ResumePoint
import io.github.igarashitm.shadowcast.transcript.SegmentFinisher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParakeetLogicTest {
    private class Lines : Logger {
        val lines = mutableListOf<String>()

        override fun i(message: String) {
            lines += message
        }

        override fun w(message: String, error: Throwable?) {
            lines += "W $message"
        }
    }

    private class Marks : MarkStore {
        val values = HashMap<String, Any?>()

        override fun getString(key: String) = values[key] as String?

        override fun putString(key: String, value: String?) {
            values[key] = value
        }

        override fun getInt(key: String) = values[key] as Int? ?: 0

        override fun putInt(key: String, value: Int) {
            values[key] = value
        }
    }

    private fun phrase(startMs: Long, endMs: Long) =
        Phrase(startMs, endMs, startMs + 100, endMs - 100, ShortArray(((endMs - startMs) * 16).toInt()))

    @Test
    fun phrasesGetMeasuredWordTimesAndNameCorrection() = runBlocking {
        val log = Lines()
        var now = 0L
        val recognizer = TokenRecognizer {
            now += 300
            RecognizedTokens(
                "Jameson said hi.",
                listOf("▁Jame", "son", "▁said", "▁hi", "."),
                floatArrayOf(0.2f, 0.4f, 0.8f, 1.2f, 1.4f),
                null,
            )
        }
        val finisher = SegmentFinisher(NameCorrector(listOf("Jamison")), null, log)
        val phrases = ParakeetPhrases(recognizer, ResumePoint(5_000, 3, 40), finisher, log, clock = { now })

        val result = phrases.transcribe(phrase(5_000, 8_000))

        assertEquals(listOf("Jamison", "said", "hi."), result.segment.words.map { it.text })
        assertEquals(listOf(5_200L, 5_800L, 6_200L), result.segment.words.map { it.startMs })
        assertEquals(listOf(40, 41, 42), result.segment.words.map { it.index })
        assertEquals(3, result.segment.index)
        assertEquals(5_200L, result.segment.startMs)
        assertFalse(result.slow)
        assertTrue(log.lines.any { it.startsWith("Phrase 5000–8000 ms: 3 words, recognized in 300 ms (RTF 0.10)") })
        assertTrue(log.lines.any { it.contains("name: \"Jameson\" → \"Jamison\"") })
    }

    @Test
    fun missingTimestampsFallBackToTheEstimateAndAreLogged() = runBlocking {
        val log = Lines()
        val recognizer =
            TokenRecognizer { RecognizedTokens("two words", listOf("▁two", "▁words"), floatArrayOf(), null) }
        val phrases = ParakeetPhrases(recognizer, ResumePoint.START, SegmentFinisher(null, null, log), log)

        val words = phrases.transcribe(phrase(0, 2_000)).segment.words

        assertEquals(listOf("two", "words"), words.map { it.text })
        assertEquals(1, phrases.estimatedPhrases)
        assertTrue(log.lines.any { it.startsWith("W No token timestamps for phrase at 0 ms") })
    }

    @Test
    fun silenceAndErrorsGiveEmptySegments() = runBlocking {
        val log = Lines()
        var fail = false
        val recognizer = TokenRecognizer {
            if (fail) error("boom")
            RecognizedTokens("", emptyList(), floatArrayOf(), null)
        }
        val phrases = ParakeetPhrases(recognizer, ResumePoint.START, SegmentFinisher(null, null, log), log)
        val quiet = phrases.transcribe(phrase(0, 1_000)).segment
        fail = true
        val failed = phrases.transcribe(phrase(1_000, 2_000)).segment

        assertEquals(0 to 1_000L, quiet.startMs.toInt() to quiet.endMs)
        assertTrue(failed.words.isEmpty())
        assertEquals(1, failed.index)
        assertEquals(2, phrases.stats.phrases)
        assertEquals(2, phrases.stats.empty)
        assertEquals(1, phrases.stats.errors)
        assertEquals("boom", phrases.stats.lastError)
    }

    /** A lookup's model had the memory for 9 s: one phrase then counted as RTF 5.71 (#93). */
    @Test
    fun waitingForALookupIsNotRecognitionTime() = runBlocking {
        val log = Lines()
        var now = 0L
        val recognizer = TokenRecognizer {
            now += 9_300
            RecognizedTokens("hi", listOf("▁hi"), floatArrayOf(0f), null, recognizedMs = 300)
        }
        val phrases =
            ParakeetPhrases(recognizer, ResumePoint.START, SegmentFinisher(null, null, log), log, clock = { now })
        phrases.transcribe(phrase(0, 3_000))
        assertEquals(0.1, phrases.speed.overallFactor ?: 0.0, 1e-9)
        assertTrue(log.lines.any { it.endsWith("recognized in 300 ms (RTF 0.10), after waiting 9000 ms") })
    }

    @Test
    fun theSlowFactorMakesTheSpeedWatchFire() = runBlocking {
        val log = Lines()
        var now = 0L
        val recognizer = TokenRecognizer {
            now += 500
            RecognizedTokens("hi", listOf("▁hi"), floatArrayOf(0f), null)
        }
        val phrases = ParakeetPhrases(
            recognizer,
            ResumePoint.START,
            SegmentFinisher(null, null, log),
            log,
            SpeedWatch(window = 2, minAudioMs = 4_000),
            clock = { now },
            slowFactor = 10.0,
        )
        assertFalse(phrases.transcribe(phrase(0, 3_000)).slow)
        assertTrue(phrases.transcribe(phrase(3_000, 6_000)).slow)
        assertFalse(phrases.transcribe(phrase(6_000, 9_000)).slow)
        assertTrue(log.lines.any { it.startsWith("W Recognition is slow: RTF 1.67") })
    }

    @Test
    fun speedWatchNeedsASustainedSlowWindowAndReportsOnce() {
        val watch = SpeedWatch(window = 3, threshold = 0.8, minAudioMs = 9_000)
        assertNull(watch.recentFactor)
        assertFalse(watch.add(3_000, 3_000))
        assertFalse(watch.add(3_000, 300))
        assertFalse(watch.add(3_000, 300))
        assertFalse(watch.add(0, 100))
        assertFalse(watch.add(3_000, 3_000))
        assertFalse(watch.add(3_000, 3_000))
        assertTrue(watch.add(3_000, 3_000))
        assertFalse(watch.add(3_000, 3_000))
        assertEquals(1.0, watch.recentFactor ?: 0.0, 1e-9)
        assertEquals(15_600.0 / 21_000, watch.overallFactor ?: 0.0, 1e-9)
    }

    @Test
    fun standardIsRecommendedAndHighAccuracyGetsNoWarningWhereItFits() {
        val tb336fu = 3_800_000_000L
        assertEquals(AsrModels.PARAKEET_SMALL, ModelAdvisor.RECOMMENDED)
        assertNull("nothing measured yet", ModelAdvisor.caution(tb336fu, null, null))
        assertNull(ModelAdvisor.caution(tb336fu, 0.07, 0.22))
        assertNull(ModelAdvisor.caution(tb336fu, 0.07, null))
        assertNull("measured beats predicted", ModelAdvisor.caution(tb336fu, 0.25, 0.4))
    }

    @Test
    fun highAccuracyGetsAWarningWhenMemoryOrSpeedIsShort() {
        assertEquals(
            ModelAdvisor.Caution.LowMemory(2_800_000_000L),
            ModelAdvisor.caution(2_800_000_000L, null, null),
        )
        assertEquals(ModelAdvisor.Caution.Slow(0.9, measured = true), ModelAdvisor.caution(8_000_000_000L, 0.07, 0.9))
        val predicted = ModelAdvisor.caution(8_000_000_000L, 0.25, null) as ModelAdvisor.Caution.Slow
        assertFalse(predicted.measured)
        assertEquals(0.25 * ModelAdvisor.LARGE_TO_SMALL_SPEED, predicted.rtf, 1e-9)
    }

    @Test
    fun aDownloadedHighAccuracyModelIsStillUsed() {
        val onlyLarge = { model: AsrModel -> model == AsrModels.PARAKEET_LARGE }
        assertEquals(AsrModels.PARAKEET_LARGE, EngineChoice.installed(AsrModels.PARAKEET_LARGE) { true })
        assertEquals(AsrModels.PARAKEET_LARGE, EngineChoice.installed(null, onlyLarge))
    }

    @Test
    fun onlyRealFailuresWithTheModelLoadedCount() {
        val marks = Marks()
        val log = Lines()
        var now = 1_000L
        val guard = CrashGuard(marks, log) { now }
        val large = AsrModels.PARAKEET_LARGE
        fun exit(kind: ProcessExit.Kind, foreground: Boolean = true) = ProcessExit(kind, now + 10, foreground, "test")
        fun run(vararg exits: ProcessExit) {
            guard.loading(large)
            CrashGuard(marks, log) { now }.checkPreviousRun(exits.toList())
            now += 1_000
        }

        guard.checkPreviousRun(emptyList())
        run(exit(ProcessExit.Kind.OTHER))
        run(exit(ProcessExit.Kind.LOW_MEMORY, foreground = false))
        run()
        run(ProcessExit(ProcessExit.Kind.CRASH, 0, true, "before the model loaded"))
        guard.loading(large)
        guard.released()
        guard.checkPreviousRun(listOf(exit(ProcessExit.Kind.CRASH)))
        assertNull("swipes, updates, background kills and ends without a record don't count", guard.fallBack(large))

        run(exit(ProcessExit.Kind.NATIVE_CRASH))
        assertNull(guard.fallBack(large))
        run(exit(ProcessExit.Kind.LOW_MEMORY, foreground = true))
        assertEquals(AsrModels.PARAKEET_SMALL, guard.fallBack(large))
        assertNull(guard.fallBack(AsrModels.PARAKEET_SMALL))
        assertTrue(
            log.lines.contains(
                "W The app failed while parakeet-tdt-0.6b-v2 was loaded or running (2 times): LOW_MEMORY",
            ),
        )
        assertTrue(log.lines.any { it.startsWith("Not counted as a failure of parakeet-tdt-0.6b-v2: no exit record") })
        assertTrue(
            log.lines.any {
                it.startsWith("Previous process ended with parakeet-tdt-0.6b-v2 loaded: LOW_MEMORY")
            },
        )

        guard.reset(large)
        assertNull(guard.fallBack(large))
    }

    @Test
    fun countsFromBeforeExitReasonsAreForgottenOnce() {
        val marks = Marks()
        val log = Lines()
        marks.putInt("crashes.parakeet-tdt-0.6b-v2", 2)
        val guard = CrashGuard(marks, log)
        guard.forgetUncheckedCounts()
        assertNull(guard.fallBack(AsrModels.PARAKEET_LARGE))
        marks.putInt("crashes.parakeet-tdt-0.6b-v2", 2)
        guard.forgetUncheckedCounts()
        assertEquals("only once", AsrModels.PARAKEET_SMALL, guard.fallBack(AsrModels.PARAKEET_LARGE))
    }

    @Test
    fun theEngineFollowsTheSettingAndWhatIsInstalled() = runBlocking {
        val large = AsrModels.PARAKEET_LARGE
        val small = AsrModels.PARAKEET_SMALL
        assertEquals(
            EngineDecision.Parakeet(large),
            EngineChoice.decide(Engine.AUTOMATIC, {
                error("not asked")
            }, large),
        )
        assertEquals(EngineDecision.Advanced(offerModel = true), EngineChoice.decide(Engine.AUTOMATIC, { true }, null))
        assertTrue((EngineChoice.decide(Engine.AUTOMATIC, { false }, null) as EngineDecision.Basic).offerModel)
        assertEquals(
            EngineDecision.Parakeet(small),
            EngineChoice.decide(Engine.PARAKEET, {
                error("not asked")
            }, small),
        )
        assertEquals(
            "Gemini Nano before Basic without a model",
            EngineDecision.Advanced(offerModel = true),
            EngineChoice.decide(Engine.PARAKEET, { true }, null),
        )
        assertTrue((EngineChoice.decide(Engine.PARAKEET, { false }, null) as EngineDecision.Basic).offerModel)
        assertFalse((EngineChoice.decide(Engine.ML_KIT_BASIC, { true }, large) as EngineDecision.Basic).offerModel)

        assertEquals(small, EngineChoice.installed(small) { true })
        assertEquals(large, EngineChoice.installed(small) { it == large })
        assertEquals(large, EngineChoice.installed(null) { true })
        assertNull(EngineChoice.installed(large) { false })
        assertEquals(Engine.ML_KIT_BASIC, Engine.of("mlkit-basic"))
        assertNull(Engine.of("x"))
    }

    @Test
    fun theLogSaysWhyAChosenParakeetIsntUsed() = runBlocking {
        val advanced = EngineChoice.decide(Engine.PARAKEET, { true }, null)
        assertEquals(
            "Parakeet is chosen, but no model is downloaded yet",
            EngineChoice.fallbackReason(Engine.PARAKEET, advanced, "en"),
        )
        assertNull(EngineChoice.fallbackReason(Engine.AUTOMATIC, advanced, "en"))
        val parakeet = EngineDecision.Parakeet(AsrModels.PARAKEET_SMALL)
        assertNull(EngineChoice.fallbackReason(Engine.PARAKEET, parakeet, "en"))
    }

    @Test
    fun geminiNanoCanBeChosenOverADownloadedModel() = runBlocking {
        val large = AsrModels.PARAKEET_LARGE
        val chosen = Engine.GEMINI_NANO
        val advanced = EngineChoice.decide(chosen, { true }, large)
        assertEquals("nothing to offer", EngineDecision.Advanced(), advanced)
        assertNull(EngineChoice.fallbackReason(chosen, advanced, "en"))

        val parakeet = EngineChoice.decide(chosen, { false }, large)
        assertEquals("as Automatic", EngineDecision.Parakeet(large), parakeet)
        assertTrue(EngineChoice.fallbackReason(chosen, parakeet, "en").orEmpty().contains("isn't available for en"))
        assertNull(EngineChoice.fallbackReason(Engine.AUTOMATIC, parakeet, "en"))
        assertTrue((EngineChoice.decide(chosen, { false }, null) as EngineDecision.Basic).offerModel)

        for (available in listOf(true, false)) {
            for (language in listOf("ja", "sv")) {
                assertEquals(
                    EngineChoice.decide(Engine.AUTOMATIC, { available }, large, language),
                    EngineChoice.decide(chosen, { available }, large, language),
                )
            }
        }
    }

    @Test
    fun theOldGeminiNanoSwitchMigratesToTheSameEngine() {
        assertEquals(Engine.AUTOMATIC, migratedEngine(usedGeminiNano = true))
        assertEquals(Engine.ML_KIT_BASIC, migratedEngine(usedGeminiNano = false))
    }

    @Test
    fun onlyMlKitNeedsTheMicrophonePermission() {
        assertTrue(EngineDecision.Advanced().needsRecordAudio)
        assertFalse(EngineDecision.Unavailable("xx").needsRecordAudio)
        assertTrue(EngineDecision.Basic("ML Kit Basic is chosen in Settings", offerModel = false).needsRecordAudio)
        assertFalse(EngineDecision.Parakeet(AsrModels.PARAKEET_SMALL).needsRecordAudio)
    }
}
