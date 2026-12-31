package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport.EngineRun
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport.PhraseTiming
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport.Reference
import io.github.igarashitm.shadowcast.transcript.TextUnits
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseBenchmarkTest {
    @Test
    fun japaneseIsComparedInNormalizedCharacters() {
        assertEquals(listOf("今", "日", "は", "1", "0", "時", "カ", "ナ"), TextUnits.CHARACTERS.of("今日は、１０時。ｶﾅ！"))
        assertEquals(TextUnits.CHARACTERS, TextUnits.forLanguage("ja"))
        assertEquals(TextUnits.WORDS, TextUnits.forLanguage("en"))
        assertEquals(listOf("𠮷", "野"), TextUnits.CHARACTERS.of("𠮷野"))
        val cer = WordErrorRate.of("今日はいい天気です。", "今日はいい元気です", TextUnits.CHARACTERS)
        assertEquals(1, cer.substitutions)
        assertEquals(9, cer.referenceWords)
    }

    private fun run(engine: String, vararg texts: String) = EngineRun(
        engine,
        null,
        null,
        texts.mapIndexed { i, t -> PhraseTiming(5_000, 1_000, t, true, i * 5_000L) },
        texts.joinToString(" "),
        null,
    )

    @Test
    fun clipsAreScoredOneByOneInCharacters() {
        val reference = Reference.Clips(
            "FLEURS ja test",
            listOf(Reference.Clip("1743-5088", "地殻が薄いため、海が多い。"), Reference.Clip("1754-8923", "溶岩が浮上します。")),
        )
        val report = AsrBenchmarkReport(
            "FLEURS ja test, 2 clips",
            10_000,
            reference,
            listOf(run("Zipformer", "地殻が薄いため海が多い", "溶岩が浮上します"), run("ML Kit Basic (ja-JP)", "地殻が薄いので海が多い", "")),
            "device",
            language = "ja",
            notes = listOf("convention: loanwords in katakana"),
        )
        assertEquals(0.0, report.werOf(report.runs[0])?.rate ?: -1.0, 1e-9)
        val mlKit = report.werOf(report.runs[1])
        assertEquals(19, mlKit?.referenceWords)
        assertEquals(8, mlKit?.deletions)
        assertNull(report.unmatchedOf(report.runs[0]))
        val text = report.format()
        assertTrue(text, text.startsWith("ASR benchmark: FLEURS ja test, 2 clips (0:10), ja"))
        assertTrue(text, text.contains("convention: loanwords in katakana"))
        assertTrue(text, text.contains("CER (character error rate) after NFKC"))
        assertTrue(text, text.contains("engine | load | RTF | phrase RTF p50/p90 | peak RSS | CER (S/D/I)"))
        assertTrue(text, text.contains("Reference: FLEURS ja test, 2 clips, 19 characters"))
        assertTrue(text, text.contains("1754-8923 | 0.0% | 100.0%"))
    }

    @Test
    fun anUntimedJapaneseTranscriptIsFoundByCharacters() {
        val transcript = "昨日の話の続きです。今日は東京の天気について話します。とても暑い一日でした。明日は雨が降るそうです。"
        val report = AsrBenchmarkReport(
            "episode",
            20_000,
            Reference.Untimed(listOf("前置きです。$transcript", "おわり。")),
            listOf(run("Zipformer", "広告です今日は東京の天気について話しますとても暑い一日でした", "明日は雨が降るそうです")),
            "device",
            language = "ja",
        )
        val cer = report.werOf(report.runs[0])
        assertTrue("${report.referenceText}", report.span != null)
        assertTrue("$cer", (cer?.rate ?: 1.0) < 0.2)
    }

    @Test
    fun aJapaneseRunShowsTheCharacterRateWithoutUnmatched() {
        val transcript = "昨日の話の続きです。今日は東京の天気について話します。とても暑い一日でした。明日は雨が降るそうです。"
        val ad = "新発売ビール工場直送限定販売中お買い求めください電話番号"
        val report = AsrBenchmarkReport(
            "episode",
            20_000,
            Reference.Untimed(listOf(transcript)),
            listOf(run("Zipformer", ad, transcript)),
            "device",
            language = "ja",
        )
        val text = report.format()
        assertTrue(text, text.contains("CER (S/D/I) | CER without unmatched"))
        assertTrue(
            text,
            text.contains("Unmatched output (likely ads/intro): ${report.unmatchedOf(report.runs[0])} characters"),
        )
    }

    @Test
    fun aUserReferenceSetsTheSpanSpeakersAndConventions() {
        val reference = UserReference.parse(
            "\uFEFF# Draft reference from Zipformer.\n" +
                "# convention: loanwords in katakana\n" +
                "# convention: \n" +
                "[20:00.0] 宮川: 今日はですね、\n" +
                "[20:04.5] Speaker 2: はい。\n" +
                "時刻は10:30です。\n" +
                "[1:00:01.2] Tomo：最後です\n" +
                "# end: 1:00:10.0\n",
        )
        assertEquals(listOf("# convention: loanwords in katakana".removePrefix("# ")), reference.conventions)
        assertEquals(20 * 60_000L, reference.startMs)
        assertEquals(3_610_000L, reference.spanEndMs)
        assertEquals(listOf("宮川", "Speaker 2", null, "Tomo"), reference.lines.map { it.speaker })
        assertEquals("今日はですね、 はい。 時刻は10:30です。 最後です", reference.text)
        val speakers = reference.speakerSegments()
        assertEquals(listOf("宮川", "Speaker 2", "Tomo"), speakers.map { it.speaker })
        assertEquals(1_204_500L to 3_601_200L, speakers[1].startMs to speakers[1].endMs)
        assertEquals(3_610_000L, speakers[2].endMs)
        assertNull(UserReference.parse("plain text only").startMs)
        assertEquals(10_000L + 5_000, UserReference.parse("[0:05.0] a").spanEndMs)
    }

    @Test
    fun aDraftReadsBackAsItsOwnReference() {
        val phrases =
            listOf(
                PhraseTiming(4_000, 1_000, "今日は", startMs = 1_200_000),
                PhraseTiming(1, 1, " ", startMs = 1_204_000),
                PhraseTiming(3_000, 500, "はい", startMs = 3_601_200),
            )
        val draft = UserReference.draft("Zipformer", phrases, 3_610_000)
        assertTrue(draft, draft.contains("[20:00.0] 今日は\n[1:00:01.2] はい\n# end: 1:00:10.0"))
        val back = UserReference.parse(draft)
        assertEquals("今日は はい", back.text)
        assertTrue(back.conventions.isEmpty())
        assertEquals(1_200_000L, back.startMs)
        assertEquals("59:59.9", UserReference.formatTime(3_599_950))
    }

    private fun tar(vararg files: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((name, data) in files) {
            val header = ByteArray(512)
            name.toByteArray().copyInto(header)
            String.format("%011o\u0000", data.size).toByteArray().copyInto(header, 124)
            header[156] = '0'.code.toByte()
            out.write(header)
            out.write(data)
            out.write(ByteArray((512 - data.size % 512) % 512))
        }
        out.write(ByteArray(1024))
        return out.toByteArray()
    }

    @Test
    fun fleursClipsAreReadAndExtractedSafely() {
        val tsv = "1743\t17808260654685775088.wav\t技術決定論の解釈は、2つあります。\tnorm\tchars\t171840\tMALE\nbad line\n"
        val clips = Fleurs.parseTsv(tsv)
        assertEquals(listOf(Fleurs.Clip("1743-5088", "17808260654685775088.wav", "技術決定論の解釈は、2つあります。")), clips)

        val dir = Files.createTempDirectory("fleurs").toFile()
        try {
            val archive = tar(
                "test/other.wav" to ByteArray(700) { 1 },
                "test/../../evil.wav" to ByteArray(3) { 2 },
                "test/a.wav" to ByteArray(10) { 3 },
            )
            val written = Fleurs.extract(ByteArrayInputStream(archive), setOf("a.wav", "evil.wav"), dir)
            assertEquals(2, written)
            assertEquals(10L, File(dir, "a.wav").length())
            assertEquals("a path in the archive never leaves the folder", 3L, File(dir, "evil.wav").length())
            assertTrue(!File(dir, "other.wav").exists())
            assertEquals(0, Fleurs.extract(ByteArrayInputStream(ByteArray(0)), setOf("x.wav"), dir))
        } finally {
            dir.deleteRecursively()
        }
    }
}
