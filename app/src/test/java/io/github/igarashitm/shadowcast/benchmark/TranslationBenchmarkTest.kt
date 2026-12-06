package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Direction
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Engine
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Run
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Variant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The translation benchmark's sets, numbers and report (#88), on synthetic text. */
class TranslationBenchmarkTest {
    private val englishTsv =
        "1\ta.wav\tThe cat sleeps.\n2\tb.wav\tIt rains.\n2\tc.wav\tIt rains.\n4\td.wav\tOnly English.\n"
    private val japaneseTsv = "2\tx.wav\t雨が降る。\n1\ty.wav\t猫が寝る。\n3\tz.wav\t日本語だけ。\n"

    @Test
    fun fleursPairsAreMatchedBySentenceIdOnce() {
        assertEquals(
            listOf("It rains." to "雨が降る。", "The cat sleeps." to "猫が寝る。"),
            TranslationBenchmark.fleursPairs(englishTsv, japaneseTsv),
        )
    }

    @Test
    fun fleursRunsBothWaysAndTheScriptOnlyIntoJapanese() {
        val sets = TranslationBenchmark.sets(listOf("It rains." to "雨が降る。"), listOf("Welcome back."))
        assertEquals(
            listOf("FLEURS en→ja", "Spoken en→ja", "Test podcast en→ja", "FLEURS ja→en", "Spoken ja→en"),
            sets.map { "${it.name} ${it.direction.label}" },
        )
        assertEquals("雨が降る。", sets[0].sentences.single().reference)
        assertEquals("It rains.", sets[3].sentences.single().reference)
        assertTrue(sets[0].scored)
        assertFalse(sets[1].scored)
    }

    @Test
    fun withoutFleursOrTheScriptOnlyTheSpokenSetsRun() {
        assertEquals(listOf("Spoken", "Spoken"), TranslationBenchmark.sets(emptyList(), emptyList()).map { it.name })
    }

    @Test
    fun percentilesAreNearestRank() {
        val times = listOf(50L, 10L, 40L, 20L, 30L, 100L, 60L, 70L, 80L, 90L)
        assertEquals(50L, TranslationBenchmark.percentile(times, 50))
        assertEquals(90L, TranslationBenchmark.percentile(times, 90))
        assertEquals(7L, TranslationBenchmark.percentile(listOf(7L), 90))
        assertNull(TranslationBenchmark.percentile(emptyList(), 50))
    }

    @Test
    fun anHourIsProjectedFromTheTimePerSourceCharacter() {
        val run = Run(Variant(Engine.ELAN_MT, false), Direction.EN_JA, timesMs = listOf(100, 200), sourceChars = 600)
        assertEquals(300L * 54_000 / 600, run.hourMs)
        val japanese = run.copy(direction = Direction.JA_EN)
        assertEquals(300L * 18_000 / 600, japanese.hourMs)
        assertNull(run.copy(sourceChars = 0).hourMs)
    }

    @Test
    fun aFailedSentenceScoresAsEmpty() {
        val set = TranslationBenchmark.TestSet(
            "FLEURS",
            Direction.EN_JA,
            listOf(TranslationBenchmark.Sentence("A.", "猫"), TranslationBenchmark.Sentence("B.", "犬")),
        )
        val run = Run(Variant(Engine.ML_KIT, false), Direction.EN_JA, outputs = mapOf("FLEURS" to listOf("猫", null)))
        assertEquals(Chrf.corpus(listOf("猫" to "猫", "" to "犬")), TranslationBenchmark.chrf(run, set)!!, 1e-9)
    }

    @Test
    fun theReportSummarizesEachVariantAndShowsTheSpokenSetSideBySide() {
        val sets = TranslationBenchmark.sets(listOf("It rains." to "雨が降る。"), emptyList())
            .filter { it.direction == Direction.EN_JA }
        val spoken = TranslationBenchmark.SPOKEN_EN.map { "訳" }
        val runs = listOf(
            Run(
                Variant(Engine.ML_KIT, false),
                Direction.EN_JA,
                loadMs = 120,
                outputs = mapOf("FLEURS" to listOf("雨が降る。"), "Spoken" to spoken.mapIndexed { i, s -> s + i }),
                timesMs = listOf(40, 60),
                sourceChars = 54,
                peakRssBytes = 300L * 1024 * 1024,
            ),
            Run(
                Variant(Engine.ELAN_MT, true),
                Direction.EN_JA,
                outputs = mapOf("FLEURS" to listOf("雨。"), "Spoken" to List(spoken.size) { null }),
                timesMs = listOf(10),
                sourceChars = 9,
            ),
            Run(Variant(Engine.M2M100, false), Direction.EN_JA, error = "no model loaded"),
        )
        val report = TranslationBenchmark.report("Pixel Test", sets, runs)
        assertTrue(report, report.contains("Device: Pixel Test"))
        assertTrue(report, report.contains("## en→ja"))
        assertFalse(report, report.contains("## ja→en"))
        assertTrue(
            report,
            report.contains(
                "ML Kit: chrF 100.0 (FLEURS 1); load 120 ms; per sentence median 40 ms, p90 60 ms; " +
                    "an hour ≈ 1.7 min; peak RSS 300 MB",
            ),
        )
        assertTrue(report, report.contains("ElanMT-BT · cleaned: chrF "))
        assertTrue(report, report.contains("12 failed"))
        assertTrue(report, report.contains("M2M100 418M: didn't run (no model loaded)"))
        assertTrue(
            report,
            report.contains(
                "### Spoken (en→ja)\n1. It was, like, huge.\n   ML Kit: 訳0\n   ElanMT-BT · cleaned: (failed)\n",
            ),
        )
        assertFalse(report, report.contains("   M2M100 418M:"))
        assertTrue(
            report,
            report.endsWith("ElanMT-BT: Mitsua, CC BY-SA 4.0. M2M100 418M: Meta, MIT. FLEURS: Google, CC BY 4.0.\n"),
        )
    }
}
