package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Direction
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Engine
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Run
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Variant
import java.io.File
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

    private val lookups =
        LlmLookupBenchmark.parse(File("src/test/resources/llm-benchmark/llm-lookups.json").readText())

    @Test
    fun fleursPairsAreMatchedBySentenceIdOnce() {
        assertEquals(
            listOf("It rains." to "雨が降る。", "The cat sleeps." to "猫が寝る。"),
            TranslationBenchmark.fleursPairs(englishTsv, japaneseTsv),
        )
    }

    @Test
    fun fleursRunsBothWaysAndTheScriptOnlyIntoJapanese() {
        val sets = TranslationBenchmark.sets(listOf("It rains." to "雨が降る。"), listOf("Welcome back."), lookups)
        assertEquals(
            listOf(
                "FLEURS en→ja",
                "Spoken en→ja",
                "Test podcast en→ja",
                "Lookup sentences en→ja",
                "FLEURS ja→en",
                "Spoken ja→en",
            ),
            sets.map { "${it.name} ${it.direction.label}" },
        )
        assertEquals("雨が降る。", sets[0].sentences.single().reference)
        assertEquals("It rains.", sets[4].sentences.single().reference)
        assertEquals("only FLEURS is scored", listOf(0, 4), sets.indices.filter { sets[it].scored })
    }

    @Test
    fun withoutFleursOrTheScriptTheWrittenSetsRun() {
        val sets = TranslationBenchmark.sets(emptyList(), emptyList(), lookups)
        assertEquals(listOf("Spoken", "Lookup sentences", "Spoken"), sets.map { it.name })
    }

    @Test
    fun theLookupSentencesAreTheLlmBenchmarksAndTenMore() {
        val set = TranslationBenchmark.lookupSentences(lookups)
        assertEquals(Direction.EN_JA, set.direction)
        assertFalse(set.scored)
        assertEquals(16, set.sentences.size)
        assertEquals(
            lookups.filter {
                it.id.startsWith("enja-")
            }.map { it.sentence },
            set.sentences.take(6).map { it.text },
        )
        assertEquals(
            listOf("run", "bite the bullet", "particular"),
            listOf(5, 6, 15).map { set.sentences[it].expression },
        )
    }

    @Test
    fun theLookupSentencesCountForTheTimesOnlyWhenTheyRunAlone() {
        val sets = TranslationBenchmark.sets(listOf("It rains." to "雨が降る。"), emptyList(), lookups)
            .filter { it.direction == Direction.EN_JA }
        assertEquals(listOf("FLEURS", "Spoken"), TranslationBenchmark.timed(sets).map { it.name })
        val alone = listOf(TranslationBenchmark.lookupSentences(lookups))
        assertEquals(alone, TranslationBenchmark.timed(alone))
        assertTrue("from these sets: FLEURS, Spoken.\n" in TranslationBenchmark.report("d", sets, emptyList()))
    }

    @Test
    fun theReportShowsTheLookupSentencesWithTheirExpressions() {
        val sets = listOf(TranslationBenchmark.lookupSentences(lookups))
        val run = Run(
            Variant(Engine.ML_KIT, false),
            Direction.EN_JA,
            outputs = mapOf("Lookup sentences" to List(16) { "訳$it" }),
            timesMs = List(16) { 50 },
            sourceChars = 1_600,
        )
        val report = TranslationBenchmark.report("Pixel Test", sets, listOf(run))
        assertTrue(report, "from these sets: Lookup sentences.\n" in report)
        assertTrue(report, "ML Kit: per sentence median 50 ms" in report)
        assertTrue(report, "### Lookup sentences (en→ja)\n1. When someone says" in report)
        assertTrue(
            report,
            "\n11. It's a big decision, so don't answer now. Sleep on it and call me tomorrow. [sleep on it]\n" +
                "   ML Kit: 訳10\n" in report,
        )
        assertFalse(report, "chrF" in report)
        assertFalse(report, "ja→en" in report)
    }

    @Test
    fun theLoadThatWritesTheCacheIsReportedApart() {
        val mb = 1024L * 1024
        val run = Run(
            Variant(Engine.CAT_INT4, false),
            Direction.EN_JA,
            loadMs = 900,
            timesMs = listOf(700),
            peakRssBytes = 800 * mb,
            startRssBytes = 200 * mb,
            firstLoad = TranslationBenchmark.FirstLoad(9_000, 950 * mb),
            cacheBytes = 358 * mb,
        )
        val sets = listOf(TranslationBenchmark.lookupSentences(emptyList()))
        fun line(run: Run) = TranslationBenchmark.report("d", sets, listOf(run)).lines().first { it.startsWith("CAT") }
        assertEquals(
            "CAT 0.8B int4 (LiteRT-LM): first load 9000 ms, peak RSS 950 MB; load 900 ms; cache 358 MB; " +
                "per sentence median 700 ms, p90 700 ms; peak RSS 800 MB (before 200 MB)",
            line(run),
        )
        assertTrue("load 900 ms; cache 358 MB (there before this run); per" in line(run.copy(firstLoad = null)))
    }

    @Test
    fun catIsOffByDefaultAndOnlyRunsIntoJapanese() {
        val cat = listOf(Engine.CAT_INT4, Engine.CAT_INT8, Engine.CAT_Q4)
        val default = TranslationBenchmark.runs(TranslationBenchmarkSettings())
        assertEquals(10, default.size)
        assertTrue(default.none { it.first.engine in cat })

        val variants = setOf(Variant(Engine.ML_KIT, false), Variant(Engine.CAT_INT4, false))
        assertEquals(
            listOf("ML Kit en→ja", "CAT 0.8B int4 (LiteRT-LM) en→ja", "ML Kit ja→en"),
            TranslationBenchmark.runs(TranslationBenchmarkSettings(variants)).map { (v, d) -> "${v.label} ${d.label}" },
        )
        val nothing = TranslationBenchmarkSettings(setOf(Variant(Engine.CAT_INT8, false)), setOf(Direction.JA_EN))
        assertTrue(TranslationBenchmark.runs(nothing).isEmpty())
        assertEquals(1, TranslationBenchmark.runs(nothing.copy(lookupOnly = true)).size)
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
        val sets = TranslationBenchmark.sets(listOf("It rains." to "雨が降る。"), emptyList(), emptyList())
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
            report.endsWith(
                "ElanMT-BT: Mitsua, CC BY-SA 4.0. M2M100 418M: Meta, MIT. CAT-Translate: CyberAgent, MIT. FLEURS: Google, CC BY 4.0.\n",
            ),
        )
    }
}
