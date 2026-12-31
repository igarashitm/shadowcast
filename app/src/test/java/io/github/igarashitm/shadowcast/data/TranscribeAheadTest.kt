package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.TranscribeAhead.Candidate
import io.github.igarashitm.shadowcast.transcript.SourceFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscribeAheadTest {
    @Test
    fun picksFirstDownloadedEpisodeWithoutTranscript() {
        val queue = listOf(Candidate("a", true, false), Candidate("b", true, true), Candidate("c", true, true))
        assertEquals("b", TranscribeAhead.pick(queue, currentId = null))
    }

    @Test
    fun aPublisherTranscriptThatIsReadyOrTimedNeedsNoneFromTheDevice() {
        fun needed(linked: Boolean, untimed: Boolean, ready: Boolean, complete: Boolean = false) =
            TranscribeAhead.needsTranscript(complete, SourceFacts(linked, untimed, ready, null, null))
        assertFalse("saved, no longer linked", needed(linked = false, untimed = false, ready = true))
        assertFalse("linked, not loaded yet", needed(linked = true, untimed = false, ready = false))
        assertTrue("untimed, waiting for its times", needed(linked = true, untimed = true, ready = false))
        assertFalse("untimed, timed already", needed(linked = true, untimed = true, ready = true))
        assertTrue("no publisher transcript", needed(linked = false, untimed = false, ready = false))
        assertFalse(needed(linked = false, untimed = false, ready = false, complete = true))
    }

    @Test
    fun skipsTheEpisodeOnScreen() {
        val queue = listOf(Candidate("a", true, true), Candidate("b", true, true))
        assertEquals("b", TranscribeAhead.pick(queue, currentId = "a"))
    }

    @Test
    fun looksOnlyAFewEpisodesAhead() {
        val queue = listOf(Candidate("a", false, true), Candidate("b", true, false), Candidate("c", true, true))
        assertNull(TranscribeAhead.pick(queue, currentId = null))
        assertEquals("c", TranscribeAhead.pick(queue, currentId = null, limit = 3))
    }

    @Test
    fun nothingToDo() {
        assertNull(TranscribeAhead.pick(emptyList(), currentId = null))
        assertNull(TranscribeAhead.pick(listOf(Candidate("a", true, true)), currentId = "a"))
    }

    @Test
    fun syncPicksTheFirstDownloadedPublisherTranscriptStillToSync() {
        val queue = listOf(
            TranscribeAhead.Candidate("playing", downloaded = true, needsTranscript = false, needsSync = true),
            TranscribeAhead.Candidate("streamOnly", downloaded = false, needsTranscript = false, needsSync = true),
            TranscribeAhead.Candidate("synced", downloaded = true, needsTranscript = false, needsSync = false),
            TranscribeAhead.Candidate("next", downloaded = true, needsTranscript = false, needsSync = true),
        )
        assertEquals("next", TranscribeAhead.pickSync(queue, currentId = "playing", limit = 3))
        assertEquals(null, TranscribeAhead.pickSync(queue, currentId = "playing", limit = 2))
    }

    @Test
    fun theBackgroundJobTranscribesAheadThenSyncsThenTranscribesAgain() {
        val queue = listOf(
            TranscribeAhead.Candidate("playing", downloaded = true, needsTranscript = true),
            TranscribeAhead.Candidate("sync", downloaded = true, needsTranscript = false, needsSync = true),
            TranscribeAhead.Candidate("ahead", downloaded = true, needsTranscript = true),
        )
        val redo = RetranscribeQueue(pending = listOf("old"))
        fun next(busy: Boolean = false, enabled: Boolean = true, failed: Set<String> = emptySet()) =
            TranscribeAhead.next(queue, "playing", busy, enabled, failed, redo)
        assertEquals("ahead", next())
        assertEquals("transcribing ahead off", "sync", next(enabled = false))
        assertEquals("failed ones are left out", "sync", next(failed = setOf("ahead")))
        assertEquals("old", next(failed = setOf("ahead", "sync")))
        assertEquals("the player's own work comes first", null, next(busy = true))
        assertEquals(null, TranscribeAhead.next(emptyList(), null, false, true, emptySet(), RetranscribeQueue()))
    }
}
