package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhraseNavigationTest {
    private val segments = listOf(0L, 5_000L, 9_000L).mapIndexed { i, start ->
        TranscriptSegment(i, start, start + 3_000, emptyList())
    }

    @Test
    fun previousRestartsCurrentPhrase() {
        assertEquals(1, PhraseNavigation.previous(segments, 7_000))
    }

    @Test
    fun previousGoesBackNearPhraseStart() {
        assertEquals(0, PhraseNavigation.previous(segments, 5_500))
        assertEquals(0, PhraseNavigation.previous(segments, 200))
    }

    @Test
    fun previousBeforeFirstPhraseStays() {
        val late = listOf(TranscriptSegment(0, 4_000, 6_000, emptyList()))
        assertNull(PhraseNavigation.previous(late, 1_000))
        assertNull(PhraseNavigation.previous(emptyList(), 1_000))
    }

    @Test
    fun nextGoesToFollowingPhrase() {
        assertEquals(1, PhraseNavigation.next(segments, 100))
        assertEquals(2, PhraseNavigation.next(segments, 8_000))
        assertNull(PhraseNavigation.next(segments, 9_500))
    }

    @Test
    fun nextFromBeforeFirstPhrase() {
        val late = listOf(TranscriptSegment(0, 4_000, 6_000, emptyList()))
        assertEquals(0, PhraseNavigation.next(late, 1_000))
    }
}
