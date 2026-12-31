package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.transcript.SourceFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BenchmarkSourcesTest {
    @Test
    fun episodesWithAReferenceComeFirst() {
        val ordered = BenchmarkSources.order(
            listOf(
                BenchmarkSource("1", "zebra talk", hasReference = false),
                BenchmarkSource("2", "Beta show", hasReference = true),
                BenchmarkSource("3", "alpha show", hasReference = true),
            ),
        )
        assertEquals(listOf("3", "2", "1"), ordered.map { it.id })
        assertEquals("alpha show (publisher transcript)", ordered.first().label)
        assertEquals("zebra talk", ordered.last().label)
    }

    @Test
    fun aSavedTranscriptIsTheReferenceOnlyWhenTheFeedLinksNone() {
        fun of(linked: Boolean, untimed: Boolean, ready: Boolean) =
            PublisherReference.of(SourceFacts(linked, untimed, ready, publisherRetryAtMs = null, choice = null))
        assertEquals(PublisherReference.SAVED, of(linked = false, untimed = false, ready = true))
        assertEquals(PublisherReference.LINKED, of(linked = true, untimed = false, ready = true))
        assertEquals(PublisherReference.UNTIMED, of(linked = true, untimed = true, ready = true))
        assertNull(of(linked = false, untimed = false, ready = false))
        assertEquals(
            "Old one (saved publisher transcript)",
            BenchmarkSource("1", "Old one", hasReference = true, PublisherReference.SAVED).label,
        )
    }

    @Test
    fun aRunSaysWhichPartItCovers() {
        assertEquals(BenchmarkSpan(600_000, 1_200_000, "20 min from 10:00"), BenchmarkSpan.of(10, 20))
        assertEquals(BenchmarkSpan(0, 300_000, "first 5 min"), BenchmarkSpan.of(0, 5))
        val timed = UserReference.parse("[20:00.0] a\n[25:00.0] b\n# end: 30:00.0\n")
        assertEquals(
            "the file's times win",
            BenchmarkSpan(1_200_000, 600_000, "20:00.0–30:00.0"),
            BenchmarkSpan.of(10, 5, timed),
        )
        val untimed = BenchmarkSpan.of(10, 5, UserReference.parse("only text"))
        assertEquals(600_000L to 300_000L, untimed.startMs to untimed.limitMs)

        val span = BenchmarkSpan.of(10, 20)
        assertEquals("20 min from 10:00", BenchmarkSources.running("episode", 20, span))
        assertEquals("20 FLEURS clips", BenchmarkSources.running(BenchmarkSources.FLEURS_ID, 20, span))
        assertEquals("the whole test podcast", BenchmarkSources.running(BenchmarkSources.TEST_PODCAST_ID, 20, span))
    }

    @Test
    fun untimedReferencesAreLabelled() {
        assertEquals(
            "Changelog 600 (publisher transcript, untimed)",
            BenchmarkSource("1", "Changelog 600", hasReference = true, PublisherReference.UNTIMED).label,
        )
        assertEquals("Test", BenchmarkSource(BenchmarkSources.TEST_PODCAST_ID, "Test", hasReference = true).label)
    }
}
