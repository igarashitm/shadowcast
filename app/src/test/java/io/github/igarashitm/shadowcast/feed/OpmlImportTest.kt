package io.github.igarashitm.shadowcast.feed

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpmlImportTest {
    private val feeds = (1..6).map { OpmlFeed("Show $it", "https://example.com/$it.xml") }

    @Test
    fun skipsSubscribedFeedsAndKeepsGoingPastFailures() = runTest {
        val subscribed = setOf(feeds[0].url, feeds[3].url)
        val progress = mutableListOf<Int>()
        val outcome = OpmlImport(
            isSubscribed = { it in subscribed },
            subscribe = { url ->
                if (url == feeds[2].url) throw FeedException(FeedError.NotAFeed)
                url.filter(Char::isDigit).toLong()
            },
        ).run(feeds) { progress += it }
        assertEquals(listOf(2L, 5L, 6L), outcome.imported.sorted())
        assertEquals(2, outcome.skipped)
        assertEquals(listOf(feeds[2]), outcome.failed.map { it.first })
        assertTrue(outcome.failed.single().second is FeedException)
        assertEquals("each feed counts once", (1..6).toList(), progress)
    }

    @Test
    fun subscribesOnlyAFewAtATime() = runTest {
        var running = 0
        var most = 0
        OpmlImport(
            isSubscribed = { false },
            subscribe = {
                running++
                most = maxOf(most, running)
                delay(100)
                running--
                1L
            },
            parallelism = 2,
        ).run(feeds)
        assertEquals(2, most)
    }

    @Test
    fun anEmptyFileImportsNothing() = runTest {
        val outcome = OpmlImport(isSubscribed = { false }, subscribe = { error("not called") }).run(emptyList())
        assertEquals(OpmlImport.Outcome(emptyList(), 0, emptyList()), outcome)
    }
}
