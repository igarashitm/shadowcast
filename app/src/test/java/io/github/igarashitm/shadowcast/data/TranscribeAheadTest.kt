package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.TranscribeAhead.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranscribeAheadTest {
    @Test
    fun picksFirstDownloadedEpisodeWithoutTranscript() {
        val queue = listOf(Candidate("a", true, false), Candidate("b", true, true), Candidate("c", true, true))
        assertEquals("b", TranscribeAhead.pick(queue, currentId = null))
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
}
