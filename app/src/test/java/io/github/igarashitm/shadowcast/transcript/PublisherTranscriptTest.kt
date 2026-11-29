package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.feed.TranscriptLink
import io.github.igarashitm.shadowcast.transcript.PublisherTranscript.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PublisherTranscriptTest {
    private fun resource(name: String): String =
        checkNotNull(javaClass.getResource("/transcripts/$name")) { "missing $name" }.readText()

    private fun link(type: String, language: String? = null) =
        TranscriptLink("https://example.com/$type", type, language, null)

    @Test
    fun recognizesTimedFormats() {
        assertEquals(Format.VTT, PublisherTranscript.formatOf("text/vtt"))
        assertEquals(Format.SRT, PublisherTranscript.formatOf("application/x-subrip"))
        assertEquals(Format.SRT, PublisherTranscript.formatOf("application/srt"))
        assertEquals(Format.JSON, PublisherTranscript.formatOf("application/json; charset=utf-8"))
        assertNull(PublisherTranscript.formatOf("text/html"))
        assertNull(PublisherTranscript.formatOf("text/plain"))
    }

    @Test
    fun choosesBestEnglishTimedTranscript() {
        val links = listOf(link("text/html"), link("application/srt"), link("text/vtt"), link("application/json", "es"))
        assertEquals("text/vtt", PublisherTranscript.choose(links)?.type)
        assertEquals(
            "application/json",
            PublisherTranscript.choose(listOf(link("text/vtt"), link("application/json", "en-US")))?.type,
        )
        assertNull(PublisherTranscript.choose(listOf(link("text/html"), link("text/vtt", "ja"))))
        assertNull(PublisherTranscript.choose(emptyList()))
    }

    @Test
    fun parsesWebVttWithVoicesAndSpeakerPrefixes() {
        val cues = PublisherTranscript.parse(Format.VTT, resource("episode.vtt"))

        assertEquals(4, cues.size)
        assertEquals(Cue(500, 3_000, "Welcome back to Shadow Practice.", "Linda"), cues[0])
        assertEquals(Cue(3_200, 5_900, "Thanks for having me & my notes.", "Sam Smith"), cues[1])
        assertEquals(Cue(6_000, 8_500, "Let's get the hang of it.", "LINDA"), cues[2])
        assertEquals(Cue(9_000, 10_000, "- [music]", null), cues[3])
    }

    @Test
    fun parsesSrtWithWindowsLineEndings() {
        val cues = PublisherTranscript.parse(Format.SRT, resource("episode.srt"))

        assertEquals(
            listOf(
                Cue(1_000, 4_000, "Good morning, everyone.", "Sam"),
                Cue(4_500, 7_250, "Today we talk about shadowing.", null),
            ),
            cues,
        )
    }

    @Test
    fun parsesJsonSegments() {
        val cues = PublisherTranscript.parse(Format.JSON, resource("episode.json"))

        assertEquals(8, cues.size)
        assertEquals(Cue(500, 900, "Welcome", "Linda"), cues[0])
        assertEquals(Cue(5_600, 5_600, "  ", "Sam"), cues[7])
    }

    @Test
    fun subtitleCuesBecomeSegmentsWithSpreadWords() {
        val segments = PublisherTranscript.toSegments(
            Format.VTT,
            PublisherTranscript.parse(Format.VTT, resource("episode.vtt")),
        )

        assertEquals(4, segments.size)
        val first = segments[0]
        assertEquals(listOf("Welcome", "back", "to", "Shadow", "Practice."), first.words.map { it.text })
        assertEquals(500, first.startMs)
        assertEquals(3_000, first.endMs)
        assertTrue(first.words.zipWithNext().all { (a, b) -> a.startMs < b.startMs })
        assertTrue(first.words.all { it.startMs in 500L..3_000L })
        assertEquals(segments.flatMap { it.words }.indices.toList(), segments.flatMap { it.words }.map { it.index })
        assertEquals(segments.indices.toList(), segments.map { it.index })
        assertTrue(segments.all { s -> s.words.all { it.segmentIndex == s.index } })
    }

    @Test
    fun jsonWordsKeepTheirTimesAndFormSentences() {
        val segments = PublisherTranscript.toSegments(
            Format.JSON,
            PublisherTranscript.parse(Format.JSON, resource("episode.json")),
        )

        assertEquals(
            listOf("Welcome back.", "Ready to start", "Yes", "absolutely"),
            segments.map { s ->
                s.words.joinToString(" ") { it.text }
            },
        )
        assertEquals(listOf(500L, 900L), segments[0].words.map { it.startMs })
        assertEquals(1_200, segments[0].endMs)
        assertEquals(listOf(1_400L, 1_800L, 2_000L), segments[1].words.map { it.startMs })
        assertEquals(5_000, segments[3].startMs)
    }

    @Test
    fun longJsonRunsAreCappedPerSegment() {
        val cues = (0 until 70).map { i -> Cue(i * 300L, i * 300L + 250, "word$i", null) }
        val segments = PublisherTranscript.toSegments(Format.JSON, cues)

        assertEquals(listOf(30, 30, 10), segments.map { it.words.size })
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyTranscriptIsRejected() {
        PublisherTranscript.toSegments(
            Format.VTT,
            PublisherTranscript.parse(Format.VTT, "WEBVTT\n\nNOTE nothing here\n"),
        )
    }

    @Test
    fun parsesTimestamps() {
        assertEquals(3_723_456L, PublisherTranscript.timestampMs("01:02:03.456"))
        assertEquals(3_723_456L, PublisherTranscript.timestampMs("01:02:03,456"))
        assertEquals(62_500L, PublisherTranscript.timestampMs("01:02.5"))
        assertNull(PublisherTranscript.timestampMs("62"))
        assertNull(PublisherTranscript.timestampMs("aa:bb"))
        assertNull(PublisherTranscript.timestampMs("x:01:02.000"))
    }

    @Test
    fun engineLabel() {
        assertEquals("Publisher (WebVTT)", PublisherTranscript.engine(Format.VTT))
        assertTrue(PublisherTranscript.isFromPublisher("Publisher (SRT)"))
        assertFalse(PublisherTranscript.isFromPublisher("ML Kit Basic"))
        assertFalse(PublisherTranscript.isFromPublisher(null))
        assertEquals("WebVTT", PublisherTranscript.formatLabel(PublisherTranscript.engine(Format.VTT)))
        assertNull(PublisherTranscript.formatLabel(PublisherTranscript.TIMED_ON_DEVICE))
        assertNull(PublisherTranscript.formatLabel("ML Kit Basic"))
        assertNull(PublisherTranscript.formatLabel(null))
    }

    @Test
    fun subtitleSpeakersCarryOverUntilTheNextName() {
        val segments = PublisherTranscript.toSegments(
            Format.SRT,
            PublisherTranscript.parse(Format.SRT, resource("episode.srt")),
        )
        assertEquals(listOf("Sam", "Sam"), segments.map { it.speaker })

        val vtt = PublisherTranscript.toSegments(
            Format.VTT,
            PublisherTranscript.parse(Format.VTT, resource("episode.vtt")),
        )
        assertEquals(listOf("Linda", "Sam Smith", "LINDA", "LINDA"), vtt.map { it.speaker })
        assertEquals("Let's", vtt[2].words.first().text)
    }

    @Test
    fun jsonSpeakersSplitSentences() {
        val segments = PublisherTranscript.toSegments(
            Format.JSON,
            PublisherTranscript.parse(Format.JSON, resource("episode.json")),
        )
        assertEquals(listOf("Linda", "Linda", "Sam", "Sam"), segments.map { it.speaker })
    }
}
