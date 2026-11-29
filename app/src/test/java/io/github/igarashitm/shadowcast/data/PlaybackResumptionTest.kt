package io.github.igarashitm.shadowcast.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackResumptionTest {
    private val hour = 3_600_000L

    private fun episode(id: String = "e1", positionMs: Long, playedAt: Long? = null) =
        Episode(id = id, uri = null, title = id, durationMs = hour, positionMs = positionMs, playedAt = playedAt)

    private fun resume(last: Episode?, upNext: List<Episode> = emptyList(), unplayable: Set<String> = emptySet()) =
        PlaybackResumption.of(last, upNext) { it.id !in unplayable }

    private val finished = episode("done", hour - 10_000, playedAt = 1L)

    @Test
    fun theLastEpisodeResumesWhereItWasLeft() {
        val resume = requireNotNull(resume(episode(positionMs = 1_234_000), listOf(episode("q1", 5_000))))
        assertEquals("e1", resume.episode.id)
        assertEquals(1_234_000L, resume.startMs)
        assertEquals(
            "a new episode starts at the beginning",
            0L,
            requireNotNull(resume(episode(positionMs = 0))).startMs,
        )
    }

    @Test
    fun aPlayedEpisodeLeftPartWayResumesThere() {
        assertEquals(600_000L, requireNotNull(resume(episode(positionMs = 600_000, playedAt = 1L))).startMs)
    }

    @Test
    fun afterAFinishedEpisodeUpNextStartsFromItsSavedPosition() {
        val resume = requireNotNull(resume(finished, listOf(episode("q1", 42_000), episode("q2", 0))))
        assertEquals("q1", resume.episode.id)
        assertEquals(42_000L, resume.startMs)
    }

    @Test
    fun whenTheLastEpisodeHasNoAudioUpNextStarts() {
        val resume = resume(episode(positionMs = 1_000), listOf(episode("q1", 0)), unplayable = setOf("e1"))
        assertEquals("q1", requireNotNull(resume).episode.id)
    }

    @Test
    fun upNextSkipsEpisodesThatCannotPlayOrAreFinished() {
        val upNext = listOf(episode("gone", 0), finished, episode("q3", 7_000))
        val resume = requireNotNull(resume(finished, upNext, unplayable = setOf("gone")))
        assertEquals("q3", resume.episode.id)
        assertEquals(7_000L, resume.startMs)
    }

    @Test
    fun aFinishedEpisodeIsNotStartedOverWhenUpNextHasNothing() {
        assertNull(resume(finished))
        assertNull("marked played without listening", resume(episode(positionMs = 0, playedAt = 1L)))
        assertNull(resume(finished, listOf(episode("gone", 0)), unplayable = setOf("gone")))
    }

    @Test
    fun nothingOpenedStartsUpNextOrNothing() {
        assertEquals("q1", requireNotNull(resume(null, listOf(episode("q1", 0)))).episode.id)
        assertNull(resume(null))
    }
}
