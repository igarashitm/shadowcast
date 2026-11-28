package io.github.igarashitm.shadowcast.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser

class OpmlWriterTest {
    @Test
    fun roundTripsThroughTheImporter() {
        val feeds = listOf(
            OpmlFeed("Linda & Sam's \"Shadow\" <Practice>", "https://example.com/feed.xml?a=1&b=2"),
            OpmlFeed(null, "https://example.com/other.rss"),
        )
        val xml = OpmlWriter.write(feeds)
        val parsed = OpmlParser { KXmlParser() }.parse(xml.byteInputStream())

        assertEquals(
            listOf(feeds[0], OpmlFeed("https://example.com/other.rss", "https://example.com/other.rss")),
            parsed,
        )
        assertTrue(xml.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<opml version=\"2.0\">"))
    }

    @Test
    fun dropsControlCharacters() {
        val xml = OpmlWriter.write(listOf(OpmlFeed("Bad\u0001Title", "https://example.com/f")))
        assertTrue(xml.contains("text=\"BadTitle\""))
    }

    @Test
    fun emptyListIsStillValid() {
        assertEquals(
            emptyList<OpmlFeed>(),
            OpmlParser {
                KXmlParser()
            }.parse(OpmlWriter.write(emptyList()).byteInputStream()),
        )
    }
}
