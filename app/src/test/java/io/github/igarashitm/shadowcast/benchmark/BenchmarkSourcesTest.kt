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
    fun untimedReferencesAreLabelled() {
        assertEquals(
            "Changelog 600 (publisher transcript, untimed)",
            BenchmarkSource("1", "Changelog 600", hasReference = true, PublisherReference.UNTIMED).label,
        )
        assertEquals("Test", BenchmarkSource(BenchmarkSources.TEST_PODCAST_ID, "Test", hasReference = true).label)
    }
}
