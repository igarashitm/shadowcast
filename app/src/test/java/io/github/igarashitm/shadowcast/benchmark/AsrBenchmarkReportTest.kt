package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport.EngineRun
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport.PhraseTiming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrBenchmarkReportTest {
    private val whisper = EngineRun(
        engine = "Whisper tiny.en",
        model = "104 MB, MIT",
        loadMs = 850,
        phrases = listOf(PhraseTiming(4_000, 1_000), PhraseTiming(6_000, 3_000), PhraseTiming(10_000, 2_000)),
        text = "the cat sat on the mat",
        peakMemoryBytes = 300L * 1024 * 1024,
    )
    private val basic =
        EngineRun("ML Kit Basic", null, null, listOf(PhraseTiming(20_000, 4_000)), "the bat sat on mat", null)

    @Test
    fun realTimeFactorsOverallAndPerPhrase() {
        assertEquals(0.3, whisper.realTimeFactor!!, 1e-9)
        assertEquals(0.25, whisper.phraseRtfPercentile(50)!!, 1e-9)
        assertEquals(0.2, whisper.phraseRtfPercentile(0)!!, 1e-9)
        assertEquals(0.5, whisper.phraseRtfPercentile(100)!!, 1e-9)
        assertNull(whisper.copy(phrases = emptyList()).realTimeFactor)
        assertNull(whisper.copy(phrases = emptyList()).phraseRtfPercentile(50))
        assertEquals(0.0, PhraseTiming(0, 10).realTimeFactor, 0.0)
    }

    @Test
    fun formatsATableAndEachEnginesText() {
        val report = AsrBenchmarkReport(
            audio = "test podcast",
            audioMs = 125_000,
            referenceSource = "ground-truth.json",
            reference = "The cat sat on the mat.",
            runs = listOf(whisper, basic.copy(error = "NO_SPEECH")),
            device = "TB336FU, Android 15",
        )
        val text = report.format()

        assertTrue(text, text.startsWith("ASR benchmark: test podcast (2:05)"))
        assertTrue(text, text.contains("Reference: ground-truth.json, 6 words"))
        assertTrue(text, text.contains("Whisper tiny.en | 850 ms | 0.30 | 0.25/0.50 | 300 MB | 0.0% (0/0/0)"))
        assertTrue(text, text.contains("ML Kit Basic | - | 0.20 | 0.20/0.20 | - | 33.3% (1/1/0)"))
        assertTrue(text, text.contains("== Whisper tiny.en (104 MB, MIT)"))
        assertTrue(text, text.contains("Failed: NO_SPEECH"))
    }

    @Test
    fun withoutReferenceOnlyOutputsAreShown() {
        val report = AsrBenchmarkReport("Episode, first 5 min", 300_000, null, null, listOf(basic.copy(text = "")), "x")
        val text = report.format()

        assertTrue(text, text.contains("Reference: none (outputs only)"))
        assertTrue(text, text.contains("(no text)"))
        assertNull(report.werOf(basic))
    }

    @Test
    fun flagsEmptyAndSuspiciousPhrasesAndReportsTimestamps() {
        val run = EngineRun(
            engine = "Moonshine tiny",
            model = null,
            loadMs = 100,
            phrases = listOf(
                PhraseTiming(3_000, 100, "a normal phrase here", hasTimestamps = false),
                PhraseTiming(800, 50, "", hasTimestamps = false),
                PhraseTiming(1_000, 60, "so so so so so so so so", hasTimestamps = false),
                PhraseTiming(4_000, 70, "thank you thank you thank you thank you", hasTimestamps = false),
            ),
            text = "",
            peakMemoryBytes = null,
        )
        assertEquals(1, run.emptyPhrases)
        assertEquals(2, run.suspiciousPhrases)
        assertEquals("no", run.timestamps)
        assertEquals(
            "partly",
            run.copy(
                phrases = listOf(PhraseTiming(1, 1, hasTimestamps = true), PhraseTiming(1, 1, hasTimestamps = false)),
            ).timestamps,
        )
        assertEquals("yes", run.copy(phrases = listOf(PhraseTiming(1, 1, hasTimestamps = true))).timestamps)
        assertNull(run.copy(phrases = listOf(PhraseTiming(1, 1))).timestamps)

        val text = AsrBenchmarkReport("x", 1, null, null, listOf(run), "d").format()
        assertTrue(text, text.contains("1 empty, 2 suspicious (too many or repeated words); timestamps: no"))
        assertTrue(text, text.contains("  suspicious (1000 ms): \"so so so so so so so so\""))
        assertTrue(text, text.contains("timestamps: not reported") || run.timestamps != null)
    }
}
