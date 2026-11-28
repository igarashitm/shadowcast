package io.github.igarashitm.shadowcast.feed

/** Writes subscriptions as OPML 2.0, the format podcast apps import (see [OpmlParser]). */
object OpmlWriter {
    fun write(feeds: List<OpmlFeed>, title: String = "Shadowcast subscriptions"): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<opml version=\"2.0\">\n")
        append("  <head>\n    <title>").append(escape(title)).append("</title>\n  </head>\n")
        append("  <body>\n")
        for (feed in feeds) {
            val name = escape(feed.title ?: feed.url)
            append("    <outline type=\"rss\" text=\"").append(name).append("\" title=\"").append(name)
            append("\" xmlUrl=\"").append(escape(feed.url)).append("\"/>\n")
        }
        append("  </body>\n</opml>\n")
    }

    private fun escape(text: String): String = buildString(text.length) {
        for (c in text) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> if (c >= ' ' || c == '\t') append(c)
            }
        }
    }
}
