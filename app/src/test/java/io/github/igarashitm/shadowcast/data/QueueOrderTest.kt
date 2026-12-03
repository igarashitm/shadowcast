package io.github.igarashitm.shadowcast.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueueOrderTest {
    private val q = listOf("a", "b", "c", "d")

    @Test
    fun movesWithinTheQueue() {
        assertEquals(listOf("b", "c", "a", "d"), QueueOrder.move(q, "a", 2))
        assertEquals(listOf("d", "a", "b", "c"), QueueOrder.move(q, "d", 0))
        assertEquals(listOf("b", "c", "d", "a"), QueueOrder.move(q, "a", 99))
        assertEquals(q, QueueOrder.move(q, "x", 1))
    }

    @Test
    fun playNextGoesAfterTheCurrentEpisode() {
        assertEquals(listOf("a", "d", "b", "c"), QueueOrder.playNext(q, "d", currentId = "a"))
        assertEquals(listOf("x", "a", "b", "c", "d"), QueueOrder.playNext(q, "x", currentId = null))
        assertEquals(listOf("x", "a", "b", "c", "d"), QueueOrder.playNext(q, "x", currentId = "not-queued"))
        assertEquals(listOf("b", "c", "a", "d"), QueueOrder.playNext(q, "a", currentId = "c"))
        assertEquals(q, QueueOrder.playNext(q, "a", currentId = "a"))
    }

    @Test
    fun playLastGoesToTheEnd() {
        assertEquals(listOf("b", "c", "d", "a"), QueueOrder.playLast(q, "a"))
        assertEquals(q + "x", QueueOrder.playLast(q, "x"))
    }

    private val noDates: (String) -> Long? = { null }

    @Test
    fun newDownloadsFollowThePodcastsMode() {
        assertEquals(q + "x", QueueOrder.add(q, "x", QueueMode.End, noDates))
        assertEquals(listOf("a", "x", "b", "c", "d"), QueueOrder.add(q, "x", QueueMode.Front, noDates))
        assertEquals(listOf("x"), QueueOrder.add(emptyList(), "x", QueueMode.Front, noDates))
        assertEquals(q, QueueOrder.add(q, "b", QueueMode.Front, noDates))
        assertEquals(q, QueueOrder.add(q, "b", QueueMode.End, noDates))
        assertNull(QueueOrder.add(q, "x", QueueMode.Off, noDates))
    }

    @Test
    fun severalNewEpisodesJoinBehindTheTopNewestFirstWhateverOrderTheyArriveIn() {
        val published = mapOf("a" to 1L, "b" to 2L, "c" to 3L, "d" to 4L, "n1" to 10L, "n2" to 20L, "n3" to 30L)
        val dates: (String) -> Long? = { published[it] }
        for (arrival in listOf(listOf("n1", "n2", "n3"), listOf("n3", "n1", "n2"), listOf("n2", "n3", "n1"))) {
            val queue = arrival.fold(q) { ids, id -> requireNotNull(QueueOrder.add(ids, id, QueueMode.Front, dates)) }
            assertEquals(arrival.toString(), listOf("a", "n3", "n2", "n1", "b", "c", "d"), queue)
        }
        val undated = QueueOrder.add(listOf("a", "n1"), "x", QueueMode.Front, dates)
        assertEquals(listOf("a", "n1", "x"), undated)
    }

    @Test
    fun playingMovesAnEpisodeToTheTop() {
        assertEquals(listOf("c", "a", "b", "d"), QueueOrder.playNow(q, "c"))
        assertEquals(q, QueueOrder.playNow(q, "a"))
        assertEquals(listOf("x") + q, QueueOrder.playNow(q, "x"))
        assertEquals(listOf("x"), QueueOrder.playNow(emptyList(), "x"))
    }
}
