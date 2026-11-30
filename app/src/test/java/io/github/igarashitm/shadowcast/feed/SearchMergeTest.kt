package io.github.igarashitm.shadowcast.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMergeTest {
    private fun show(feed: String, title: String = feed, language: String? = null, genres: List<String> = emptyList()) =
        SearchResult(title, null, feed, null, null, genres = genres, language = language)

    @Test
    fun theSameFeedWrittenDifferentlyIsOneShow() {
        val keys = listOf(
            "https://example.com/feed/",
            "http://example.com/feed",
            "https://www.Example.com/feed",
            "example.com/feed",
        ).map(SearchMerge::key)
        assertEquals(1, keys.distinct().size)
        assertTrue(SearchMerge.key("https://example.com/feed?id=1") != SearchMerge.key("https://example.com/feed?id=2"))
    }

    @Test
    fun aShowSeveralDirectoriesFoundAppearsOnceAndRanksHigher() {
        val merged = SearchMerge.merge(
            mapOf(
                Directory.Apple to
                    listOf(show("https://a.example/1"), show("https://shared.example/feed", "Apple's title")),
                Directory.Fyyd to listOf(
                    show(
                        "http://www.shared.example/feed/",
                        "fyyd's title",
                        language = "en",
                        genres = listOf("Technology"),
                    ),
                    show("https://f.example/1"),
                ),
            ),
        )
        assertEquals(3, merged.size)
        val shared = merged.first()
        assertEquals("Apple's title", shared.title)
        assertEquals("https://shared.example/feed", shared.feedUrl)
        assertEquals("en", shared.language)
        assertEquals(listOf("Technology"), shared.genres)
        assertEquals(listOf(Directory.Apple, Directory.Fyyd), shared.foundBy)
    }

    @Test
    fun otherShowsInterleaveByTheirOwnDirectorysRank() {
        val merged = SearchMerge.merge(
            mapOf(
                Directory.Apple to listOf(show("https://a.example/1"), show("https://a.example/2")),
                Directory.Fyyd to listOf(show("https://f.example/1"), show("https://f.example/2")),
            ),
        )
        assertEquals(
            listOf("https://a.example/1", "https://f.example/1", "https://a.example/2", "https://f.example/2"),
            merged.map { it.feedUrl },
        )
    }

    @Test
    fun aSecondAnswerOnlyNudgesTheFirstOnesOrder() {
        val apple = (1..10).map { show("https://a.example/$it") }
        val alone = SearchMerge.merge(mapOf(Directory.Apple to apple)).map { it.feedUrl }
        val both = SearchMerge.merge(
            mapOf(Directory.Apple to apple, Directory.Fyyd to listOf(show("https://f.example/1"))),
        ).map { it.feedUrl }
        assertEquals(alone, both.filter { it.startsWith("https://a.") })
    }

    @Test
    fun aDirectoryListingTheSameShowTwiceCountsItOnce() {
        val merged = SearchMerge.merge(
            mapOf(Directory.Fyyd to listOf(show("https://x.example/feed"), show("http://x.example/feed/"))),
        )
        assertEquals(1, merged.size)
    }
}
