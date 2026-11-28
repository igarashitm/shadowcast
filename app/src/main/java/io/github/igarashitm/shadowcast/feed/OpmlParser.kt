package io.github.igarashitm.shadowcast.feed

import java.io.InputStream
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory

/** A feed listed in an OPML subscription export. */
data class OpmlFeed(val title: String?, val url: String)

/**
 * Reads the OPML files podcast apps export (Podcast Addict, Snipd, Apple Podcasts, AntennaPod…).
 * Every `outline` with an `xmlUrl` is a feed, at any nesting depth (some apps group feeds in
 * category outlines). Feeds listed twice are returned once.
 */
class OpmlParser(private val newParser: () -> XmlPullParser = { XmlPullParserFactory.newInstance().newPullParser() }) {
    fun parse(input: InputStream): List<OpmlFeed> {
        val parser = newParser()
        val feeds = linkedMapOf<String, OpmlFeed>()
        var sawOpml = false
        try {
            parser.setInput(input, null)
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                when (parser.name.lowercase()) {
                    "opml" -> sawOpml = true

                    "outline" -> {
                        val url = attribute(parser, "xmlUrl")
                            ?: attribute(parser, "url")?.takeIf { looksLikeFeed(parser) }
                        val normalized = url?.let { FeedUrls.normalize(it) ?: it }
                        if (normalized != null && normalized !in feeds) {
                            val title = attribute(parser, "title") ?: attribute(parser, "text")
                            feeds[normalized] = OpmlFeed(title, normalized)
                        }
                    }
                }
            }
        } catch (e: XmlPullParserException) {
            throw FeedException(NOT_OPML, e)
        }
        if (!sawOpml) throw FeedException(NOT_OPML)
        return feeds.values.toList()
    }

    /** Some exporters put the feed in `url` instead of `xmlUrl`; only trust that when the type says it's a feed. */
    private fun looksLikeFeed(p: XmlPullParser): Boolean = attribute(p, "type")?.lowercase() in setOf("rss", "atom")

    private fun attribute(p: XmlPullParser, name: String): String? =
        (0 until p.attributeCount).firstOrNull { p.getAttributeName(it).equals(name, ignoreCase = true) }
            ?.let { p.getAttributeValue(it)?.trim()?.ifEmpty { null } }

    companion object {
        const val NOT_OPML =
            "This file isn't an OPML subscription list. Export one from your podcast app and try again."
    }
}
