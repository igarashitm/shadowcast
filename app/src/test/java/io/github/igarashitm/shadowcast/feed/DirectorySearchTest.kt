package io.github.igarashitm.shadowcast.feed

import io.github.igarashitm.shadowcast.debug.RecordingLogger
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectorySearchTest {
    private class FakeDirectory(
        override val directory: Directory,
        private val answer: (String) -> List<SearchResult>,
    ) : PodcastDirectory {
        val asked = mutableListOf<String>()

        override suspend fun search(query: String): List<SearchResult> {
            asked += query
            return answer(query)
        }
    }

    private fun show(feed: String) = SearchResult("Show $feed", null, "https://example.com/$feed.xml", null, null)

    private val log = RecordingLogger()
    private val search = DirectorySearch(log)

    private fun apple(fail: Throwable? = null) =
        FakeDirectory(Directory.Apple) { q -> fail?.let { throw it } ?: listOf(show("apple-$q")) }

    private fun fyyd(fail: Throwable? = null) =
        FakeDirectory(Directory.Fyyd) { q -> fail?.let { throw it } ?: listOf(show("fyyd-$q")) }

    @Test
    fun appleIsAskedTheCompletedQueryAndOthersTheTypedOne() = runTest {
        val apple = apple()
        val fyyd = fyyd()
        val outcome = search.search("shadow pra", listOf(apple, fyyd), { "shadow practice" }) { _, _ -> }

        assertEquals(listOf("shadow practice"), apple.asked)
        assertEquals(listOf("shadow pra"), fyyd.asked)
        assertEquals(setOf(Directory.Apple, Directory.Fyyd), (outcome as DirectorySearch.Outcome.Answered).answers.keys)
        assertTrue(log.lines.toString(), "I Search \"shadow pra\" → Apple \"shadow practice\"" in log.lines)
    }

    @Test
    fun withoutACompletionAppleGetsTheTypedQueryAndCompletionIsSkippedWithoutApple() = runTest {
        val apple = apple()
        search.search("idioms", listOf(apple), { null }) { _, _ -> }
        assertEquals(listOf("idioms"), apple.asked)

        var completed = false
        search.search("idioms", listOf(fyyd()), {
            completed = true
            it
        }) { _, _ -> }
        assertTrue("only Apple uses the completion", !completed)
    }

    @Test
    fun oneDirectoryFailingStillShowsTheOthersAndNamesIt() = runTest {
        val progress = mutableListOf<Pair<Set<Directory>, List<Directory>>>()
        val outcome = search.search(
            "idioms",
            listOf(apple(SearchException(SearchError.Unreachable)), fyyd()),
            { null },
        ) { answers, failed -> progress += answers.keys.toSet() to failed }

        assertEquals(
            DirectorySearch.Outcome.Answered(
                mapOf(Directory.Fyyd to listOf(show("fyyd-idioms"))),
                listOf(Directory.Apple),
            ),
            outcome,
        )
        assertEquals(listOf(setOf(Directory.Fyyd) to listOf(Directory.Apple)), progress)
        assertTrue(log.lines.any { it == "W Apple Podcasts search for \"idioms\" failed" })
    }

    @Test
    fun whenEveryDirectoryFailsTheFirstReasonGiven() = runTest {
        val outcome = search.search(
            "idioms",
            listOf(apple(IOException("reset")), fyyd(SearchException(SearchError.DirectoryStatus(429)))),
            { null },
        ) { _, _ -> }
        assertEquals(DirectorySearch.Outcome.Failed(SearchError.DirectoryStatus(429)), outcome)

        val unexplained = search.search("other", listOf(apple(IOException("reset"))), { null }) { _, _ -> }
        assertEquals(DirectorySearch.Outcome.Failed(null), unexplained)
    }

    @Test
    fun onlyACompleteAnswerIsKeptForTheNextTime() = runTest {
        val apple = apple()
        val fyyd = fyyd()
        search.search("idioms", listOf(apple, fyyd), { null }) { _, _ -> }

        assertEquals(
            mapOf(Directory.Apple to listOf(show("apple-idioms")), Directory.Fyyd to listOf(show("fyyd-idioms"))),
            search.cached("idioms", listOf(apple, fyyd)),
        )
        assertEquals("a subset of the directories", setOf(Directory.Fyyd), search.cached("idioms", listOf(fyyd))?.keys)
        assertNull("another query", search.cached("phrasal verbs", listOf(apple, fyyd)))

        search.search("partly", listOf(apple(IOException("reset")), fyyd), { null }) { _, _ -> }
        assertNull("one failed, so ask again", search.cached("partly", listOf(fyyd)))
    }

    @Test
    fun aDirectoryTurnedOnLaterIsAskedRatherThanServedFromTheCache() = runTest {
        val fyyd = fyyd()
        search.search("idioms", listOf(fyyd), { null }) { _, _ -> }

        assertNull(search.cached("idioms", listOf(apple(), fyyd)))
    }
}
