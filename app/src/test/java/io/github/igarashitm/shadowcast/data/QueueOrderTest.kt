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

    @Test
    fun newDownloadsFollowThePodcastsMode() {
        assertEquals(q + "x", QueueOrder.add(q, "x", QueueMode.End, firstStarted = false))
        assertEquals(listOf("x") + q, QueueOrder.add(q, "x", QueueMode.Front, firstStarted = false))
        assertEquals(listOf("a", "x", "b", "c", "d"), QueueOrder.add(q, "x", QueueMode.Front, firstStarted = true))
        assertEquals(listOf("x"), QueueOrder.add(emptyList(), "x", QueueMode.Front, firstStarted = true))
        assertEquals(q, QueueOrder.add(q, "b", QueueMode.Front, firstStarted = false))
        assertNull(QueueOrder.add(q, "x", QueueMode.Off, firstStarted = false))
    }
}
