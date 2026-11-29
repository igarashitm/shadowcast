package io.github.igarashitm.shadowcast.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.kxml2.io.KXmlParser

class OpmlParserTest {
    private val parser = OpmlParser { KXmlParser() }

    @Test
    fun readsFeedsAtAnyDepthOnce() {
        val feeds = checkNotNull(javaClass.getResourceAsStream("/feeds/subscriptions.opml")).use { parser.parse(it) }

        assertEquals(
            listOf(
                OpmlFeed("Shadow Practice", "https://example.com/shadow.xml"),
                OpmlFeed("Everyday Talk English", "https://podcasts.example.com/everyday-talk/rss"),
                OpmlFeed("Tom & Jerry Talk", "https://example.org/tj.rss"),
                OpmlFeed("Feed in url", "https://example.com/url.rss"),
            ),
            feeds,
        )
    }

    @Test
    fun rejectsOtherFiles() {
        for (text in listOf("<rss><channel/></rss>", "not xml at all")) {
            val error = assertThrows(FeedException::class.java) { parser.parse(text.byteInputStream()) }
            assertEquals(FeedError.NotOpml, error.reason)
        }
    }

    @Test
    fun acceptsEmptyLists() {
        assertEquals(emptyList<OpmlFeed>(), parser.parse("<opml><body/></opml>".byteInputStream()))
    }
}
