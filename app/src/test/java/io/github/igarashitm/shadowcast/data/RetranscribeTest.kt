package io.github.igarashitm.shadowcast.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RetranscribeTest {
    private val basic = "ML Kit Basic"
    private val advanced = "ML Kit Advanced (Gemini Nano)"

    private val episodes = listOf(
        Retranscribe.Candidate("new", downloaded = true, transcribedMs = 60_000, engine = basic),
        Retranscribe.Candidate("partial", downloaded = true, transcribedMs = 5_000, engine = advanced),
        Retranscribe.Candidate("publisher", downloaded = true, transcribedMs = 90_000, engine = "Publisher (WebVTT)"),
        Retranscribe.Candidate("removed", downloaded = false, transcribedMs = 60_000, engine = basic),
        Retranscribe.Candidate("untouched", downloaded = true, transcribedMs = 0, engine = null),
        Retranscribe.Candidate("old", downloaded = true, transcribedMs = 30_000, engine = null),
    )

    @Test
    fun onlyDownloadedOnDeviceTranscriptsAreEligibleInOrder() {
        assertEquals(listOf("new", "partial", "old"), Retranscribe.eligible(episodes))
    }

    @Test
    fun choosingByEngineIncludesTranscriptsFromBeforeEnginesWereRecorded() {
        assertEquals(listOf("new"), Retranscribe.madeWith(episodes, basic))
        assertEquals(listOf("old"), Retranscribe.madeWith(episodes, null))
        assertEquals(emptyList<String>(), Retranscribe.madeWith(episodes, "Publisher (WebVTT)"))
        assertEquals(listOf(basic to 1, advanced to 1, null to 1), Retranscribe.engines(episodes))
    }

    @Test
    fun queueKeepsOrderAndSkipsDuplicates() {
        val queue = RetranscribeQueue().add(listOf("a", "b", "a")).add(listOf("b", "c"))
        assertEquals(listOf("a", "b", "c"), queue.pending)
        assertEquals(3, queue.size)
        assertFalse(queue.isEmpty)
        assertTrue(RetranscribeQueue().isEmpty)
    }

    @Test
    fun startedEpisodesComeFirstAndThePlayersEpisodeIsLeftToThePlayer() {
        val queue = RetranscribeQueue().add(listOf("a", "b", "c")).start("b")
        assertTrue(queue.isStarted("b"))
        assertTrue(queue.isPending("a"))
        assertEquals("b", queue.next(currentId = null))
        assertEquals("a", queue.next(currentId = "b"))
        assertEquals("c", queue.next(currentId = "b", failed = setOf("a")))
        assertNull(RetranscribeQueue().next(null))
    }

    @Test
    fun onlyPendingEpisodesStart() {
        val queue = RetranscribeQueue().add(listOf("a"))
        assertSame(queue, queue.start("elsewhere"))
        val started = queue.start("a")
        assertSame(started, started.start("a"))
    }

    @Test
    fun cancelDropsOnlyTheWaitingOnes() {
        val queue = RetranscribeQueue().add(listOf("a", "b", "c")).start("a").cancel()
        assertEquals(emptyList<String>(), queue.pending)
        assertEquals(listOf("a"), queue.started)
        assertTrue(queue.finish("a").isEmpty)
    }

    @Test
    fun statusDescribesTheRunningEpisodeAndTheRest() {
        val queue = RetranscribeQueue().add(listOf("a", "b", "c")).start("a")
        val running = Episode("a", null, "Episode 506", durationMs = 100_000, transcribedMs = 42_000)

        assertEquals(
            "Re-transcribing “Episode 506” 42% · 2 more waiting (while Shadowcast is open)",
            RetranscriptionStatus.of(queue, running)!!.text,
        )
        assertEquals(
            "3 episodes to re-transcribe (while Shadowcast is open)",
            RetranscriptionStatus.of(queue, null)!!.text,
        )
        assertEquals(
            "1 episode to re-transcribe (while Shadowcast is open)",
            RetranscriptionStatus.of(RetranscribeQueue().add(listOf("x")), running)!!.text,
        )
        assertEquals(
            "Re-transcribing “Episode 506” (while Shadowcast is open)",
            RetranscriptionStatus.of(RetranscribeQueue(started = listOf("a")), running.copy(durationMs = 0))!!.text,
        )
        assertNull(RetranscriptionStatus.of(RetranscribeQueue(), running))
    }
}
