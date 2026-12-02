package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhraseSourcingTest {
    private fun phrases(vararg starts: Long) =
        starts.mapIndexed { i, s -> TranscriptSegment(i, s, s + 1_000, listOf(TranscriptWord(i, "w", s, i))) }

    private val device = phrases(0, 2_000, 4_000)
    private val publisher = phrases(0, 1_500)
    private val shift = TimeMap(listOf(TimeMap.Piece(0, 10_000)), listOf(AdSpan(0, 10_000)))

    private fun stored(show: TranscriptSource, engine: String?, alignment: StoredAlignment?, key: String? = "k") =
        PhraseSourcing.fromStore("e", show, engine, publisher, device, alignment, key, 60_000)

    @Test
    fun theOnDeviceTranscriptIsUsedWhenThePlayerShowsIt() {
        assertEquals(PlayingPhrases("e", device), stored(TranscriptSource.DEVICE, "Publisher (WebVTT)", null))
    }

    @Test
    fun aPublisherTranscriptIsUsedOnlyInAudioTime() {
        val synced = stored(TranscriptSource.PUBLISHER, "Publisher (WebVTT)", StoredAlignment("k", shift))
        assertEquals(listOf(10_000L, 11_500L), synced.segments.map { it.startMs })
        assertEquals(shift.ads, synced.ads)
        assertEquals(
            "no sync yet: its times aren't this audio's",
            device,
            stored(TranscriptSource.PUBLISHER, "Publisher (WebVTT)", null).segments,
        )
        assertEquals(
            "a sync of another file",
            device,
            stored(TranscriptSource.PUBLISHER, "Publisher (WebVTT)", StoredAlignment("other", shift)).segments,
        )
        assertEquals(
            "a failed sync",
            device,
            stored(TranscriptSource.PUBLISHER, "Publisher (WebVTT)", StoredAlignment("k", null, "failed")).segments,
        )
        val timedHere =
            stored(
                TranscriptSource.PUBLISHER,
                PublisherTranscript.TIMED_ON_DEVICE,
                StoredAlignment("k", TimeMap(listOf(TimeMap.Piece(0, 0)), listOf(AdSpan(5, 9)))),
            )
        assertEquals(publisher, timedHere.segments)
        assertEquals(listOf(AdSpan(5, 9)), timedHere.ads)
    }

    @Test
    fun mergeTakesThePlayingEpisodesRicherPhrases() {
        val view = PlayingPhrases("a", phrases(0, 2_000))
        val storedA = PlayingPhrases("a", phrases(0, 2_000, 4_000))
        assertEquals(storedA, PhraseSourcing.merge("a", view, storedA))
        assertEquals(
            "the player's on a tie",
            view,
            PhraseSourcing.merge("a", view, PlayingPhrases("a", phrases(0, 2_000))),
        )
        assertEquals(view, PhraseSourcing.merge("a", view, null))
    }

    @Test
    fun mergeComparesWithAnEmptyCandidate() {
        val view = PlayingPhrases("a", phrases(0, 2_000))
        val empty = PlayingPhrases("a", emptyList())
        assertEquals(view, PhraseSourcing.merge("a", view, empty))
        assertEquals(view, PhraseSourcing.merge("a", empty, view))
    }

    @Test
    fun anEpisodeChangeWithoutTheViewModelUsesTheStoredPhrases() {
        val stale = PlayingPhrases("a", phrases(0, 2_000, 4_000, 6_000))
        val next = PlayingPhrases("b", phrases(0))
        assertEquals(next, PhraseSourcing.merge("b", stale, next))
        assertNull("nothing for the playing episode yet", PhraseSourcing.merge("b", stale, null))
        assertNull(PhraseSourcing.merge(null, stale, next))
    }
}
