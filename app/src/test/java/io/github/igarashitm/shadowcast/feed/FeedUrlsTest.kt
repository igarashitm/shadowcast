package io.github.igarashitm.shadowcast.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedUrlsTest {
    @Test
    fun keepsHttpsUrls() {
        assertEquals("https://example.com/feed.xml?a=1", FeedUrls.normalize(" https://example.com/feed.xml?a=1 "))
    }

    @Test
    fun upgradesHttp() {
        assertEquals("https://example.com/rss", FeedUrls.normalize("http://example.com/rss"))
        assertEquals("https://example.com:8443/rss", FeedUrls.normalize("HTTP://example.com:8443/rss"))
    }

    @Test
    fun keepsHttpWhereCleartextIsPermitted() {
        val local = { host: String -> host == "10.0.2.2" }
        assertEquals("http://10.0.2.2:8000/feed.xml", FeedUrls.normalize("http://10.0.2.2:8000/feed.xml", local))
        assertEquals("http://10.0.2.2:8000/feed.xml", FeedUrls.normalize("feed:http://10.0.2.2:8000/feed.xml", local))
        assertEquals("https://example.com/rss", FeedUrls.normalize("http://example.com/rss", local))
        assertEquals("https://10.0.2.2:8000/feed.xml", FeedUrls.normalize("http://10.0.2.2:8000/feed.xml"))
    }

    @Test
    fun addsMissingScheme() {
        assertEquals("https://feeds.example.com/show", FeedUrls.normalize("feeds.example.com/show"))
    }

    @Test
    fun convertsPodcastSchemes() {
        assertEquals("https://example.com/rss", FeedUrls.normalize("feed://example.com/rss"))
        assertEquals("https://example.com/rss", FeedUrls.normalize("itpc://example.com/rss"))
        assertEquals("https://example.com/rss", FeedUrls.normalize("pcast:example.com/rss"))
        assertEquals("https://example.com/rss", FeedUrls.normalize("feed:https://example.com/rss"))
        assertEquals("https://example.com/rss", FeedUrls.normalize("feed:http://example.com/rss"))
    }

    @Test
    fun rejectsNonUrls() {
        assertNull(FeedUrls.normalize(""))
        assertNull(FeedUrls.normalize("my favourite podcast"))
        assertNull(FeedUrls.normalize("ftp://example.com/rss"))
        assertNull(FeedUrls.normalize("https://nodot/rss"))
        assertNull(FeedUrls.normalize("https://exa mple.com"))
        assertNull(FeedUrls.normalize("https://[bad"))
    }

    @Test
    fun logsOnlyTheHostOfAnAddress() {
        assertEquals("members.example.com", FeedUrls.forLog("https://members.example.com/feed/u123?auth=secret"))
        assertEquals("example.com", FeedUrls.forLog("feed:example.com/rss?token=t"))
        assertEquals("10.0.2.2", FeedUrls.forLog("http://10.0.2.2:8000/feed.xml"))
        assertEquals("an address", FeedUrls.forLog("not an address?token=t"))
    }
}
