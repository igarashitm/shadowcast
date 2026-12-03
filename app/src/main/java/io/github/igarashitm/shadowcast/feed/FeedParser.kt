package io.github.igarashitm.shadowcast.feed

import java.io.InputStream
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Parses RSS 2.0 (with the iTunes and Podcasting 2.0 namespaces) and Atom podcast feeds.
 *
 * Real feeds are messy, so the parser is lenient: unknown elements are skipped, a malformed value
 * only drops that value, and an item without a title or audio is still kept. It only fails when the
 * document isn't XML or isn't a feed at all.
 *
 * Takes the parser factory as a parameter because Android provides XmlPullParser in the platform,
 * while JVM tests use kxml2.
 */
class FeedParser(private val newParser: () -> XmlPullParser = ::defaultParser) {
    fun parse(input: InputStream, charset: String? = null): ParsedFeed {
        val parser = newParser()
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            parser.setInput(input, charset)
            while (parser.next() != XmlPullParser.START_TAG) {
                if (parser.eventType == XmlPullParser.END_DOCUMENT) throw FeedException(FeedError.NotAFeed)
            }
            return when (parser.name) {
                "rss" -> parseRss(parser)
                "feed" -> parseAtom(parser)
                else -> throw FeedException(FeedError.NotAFeed)
            }
        } catch (e: XmlPullParserException) {
            throw FeedException(FeedError.NotAFeed, e)
        }
    }

    private fun parseRss(p: XmlPullParser): ParsedFeed {
        var feed: ParsedFeed? = null
        forEachChild(p) {
            if (p.name == "channel" && p.namespace.isEmpty()) feed = parseChannel(p) else skip(p)
        }
        return feed ?: throw FeedException(FeedError.NotAFeed)
    }

    private fun parseChannel(p: XmlPullParser): ParsedFeed {
        var title: String? = null
        var author: String? = null
        var description: String? = null
        var summary: String? = null
        var link: String? = null
        var itunesImage: String? = null
        var image: String? = null
        val episodes = mutableListOf<ParsedEpisode>()
        val categories = mutableListOf<String>()
        var language: String? = null
        val persons = mutableListOf<FeedPerson>()
        forEachChild(p) {
            when (namespaceOf(p) to p.name) {
                "" to "title" -> title = text(p)
                "" to "language" -> language = text(p)?.trim()?.ifEmpty { null }
                "" to "link" -> link = text(p)
                "" to "description" -> description = text(p)
                "" to "image" -> image = parseRssImage(p)
                "" to "item" -> episodes += parseItem(p)
                ITUNES to "author" -> author = text(p)
                ITUNES to "summary" -> summary = text(p)
                ITUNES to "image" -> itunesImage = attr(p, "href")
                ITUNES to "category" -> parseCategory(p, categories)
                PODCAST to "person" -> personOf(p)?.let { persons += it }
                else -> skip(p)
            }
        }
        return ParsedFeed(
            title = title ?: "Untitled podcast",
            author = author,
            description = description ?: summary,
            link = link,
            artworkUrl = itunesImage ?: image,
            episodes = episodes,
            categories = categories.distinct(),
            language = language,
            persons = persons.distinct(),
        )
    }

    private fun parseCategory(p: XmlPullParser, into: MutableList<String>) {
        attr(p, "text")?.let { into += it }
        forEachChild(p) { if (namespaceOf(p) == ITUNES && p.name == "category") parseCategory(p, into) else skip(p) }
    }

    private fun parseRssImage(p: XmlPullParser): String? {
        var url: String? = null
        forEachChild(p) { if (p.name == "url") url = text(p) else skip(p) }
        return url
    }

    private fun parseItem(p: XmlPullParser): ParsedEpisode {
        var guid: String? = null
        var title: String? = null
        var description: String? = null
        var encoded: String? = null
        var summary: String? = null
        var publishedAt: Long? = null
        var duration: Long? = null
        var enclosure: Enclosure? = null
        var image: String? = null
        var chapters: String? = null
        val transcripts = mutableListOf<TranscriptLink>()
        val persons = mutableListOf<FeedPerson>()
        forEachChild(p) {
            when (namespaceOf(p) to p.name) {
                "" to "guid" -> guid = text(p)
                "" to "title" -> title = text(p)
                "" to "description" -> description = text(p)
                "" to "pubDate" -> publishedAt = FeedValues.parseDate(text(p))
                "" to "enclosure" -> enclosure = enclosure ?: enclosureOf(p)
                CONTENT to "encoded" -> encoded = text(p)
                ITUNES to "summary" -> summary = text(p)
                ITUNES to "title" -> title = title ?: text(p)
                ITUNES to "duration" -> duration = FeedValues.parseDuration(text(p))
                ITUNES to "image" -> image = attr(p, "href")
                PODCAST to "transcript" -> transcriptOf(p)?.let { transcripts += it }
                PODCAST to "chapters" -> chapters = attr(p, "url")
                PODCAST to "person" -> personOf(p)?.let { persons += it }
                else -> skip(p)
            }
        }
        return ParsedEpisode(
            guid = guid,
            title = title ?: "Untitled episode",
            description = listOfNotNull(encoded, description).maxByOrNull { it.length } ?: summary,
            publishedAt = publishedAt,
            durationMs = duration,
            enclosure = enclosure,
            artworkUrl = image,
            transcripts = transcripts,
            chaptersUrl = chapters,
            persons = persons.distinct(),
        )
    }

    private fun parseAtom(p: XmlPullParser): ParsedFeed {
        var title: String? = null
        var author: String? = null
        var subtitle: String? = null
        var link: String? = null
        var logo: String? = null
        val episodes = mutableListOf<ParsedEpisode>()
        forEachChild(p) {
            when (namespaceOf(p) to p.name) {
                ATOM to "title" -> title = text(p)
                ATOM to "subtitle" -> subtitle = text(p)
                ATOM to "author" -> author = parseAtomAuthor(p)
                ATOM to "link" -> link = link ?: atomLink(p, "alternate")
                ATOM to "logo", ATOM to "icon" -> logo = text(p).let { logo ?: it }
                ATOM to "entry" -> episodes += parseEntry(p)
                ITUNES to "author" -> author = author ?: text(p)
                ITUNES to "image" -> logo = attr(p, "href")
                else -> skip(p)
            }
        }
        return ParsedFeed(
            title = title ?: "Untitled podcast",
            author = author,
            description = subtitle,
            link = link,
            artworkUrl = logo,
            episodes = episodes,
        )
    }

    private fun parseAtomAuthor(p: XmlPullParser): String? {
        var name: String? = null
        forEachChild(p) { if (p.name == "name") name = text(p) else skip(p) }
        return name
    }

    private fun parseEntry(p: XmlPullParser): ParsedEpisode {
        var id: String? = null
        var title: String? = null
        var summary: String? = null
        var content: String? = null
        var published: Long? = null
        var updated: Long? = null
        var enclosure: Enclosure? = null
        var duration: Long? = null
        var image: String? = null
        forEachChild(p) {
            when (namespaceOf(p) to p.name) {
                ATOM to "id" -> id = text(p)

                ATOM to "title" -> title = text(p)

                ATOM to "summary" -> summary = text(p)

                ATOM to "content" -> content = text(p)

                ATOM to "published" -> published = FeedValues.parseDate(text(p))

                ATOM to "updated" -> updated = FeedValues.parseDate(text(p))

                ATOM to "link" -> if (enclosure == null && attr(p, "rel") == "enclosure") {
                    enclosure =
                        attr(p, "href")?.let { Enclosure(it, attr(p, "type"), attr(p, "length")?.toLongOrNull()) }
                }

                ITUNES to "duration" -> duration = FeedValues.parseDuration(text(p))

                ITUNES to "image" -> image = attr(p, "href")

                else -> skip(p)
            }
        }
        return ParsedEpisode(
            guid = id,
            title = title ?: "Untitled episode",
            description = listOfNotNull(content, summary).maxByOrNull { it.length },
            publishedAt = published ?: updated,
            durationMs = duration,
            enclosure = enclosure,
            artworkUrl = image,
            transcripts = emptyList(),
        )
    }

    private fun enclosureOf(p: XmlPullParser): Enclosure? = attr(p, "url")?.let { url ->
        Enclosure(url, attr(p, "type"), attr(p, "length")?.trim()?.toLongOrNull()?.takeIf { it > 0 })
    }

    private fun personOf(p: XmlPullParser): FeedPerson? {
        val role = attr(p, "role")?.trim()?.lowercase()?.ifEmpty { null } ?: FeedPerson.HOST
        val name = text(p)?.trim()?.replace(Regex("\\s+"), " ")?.ifEmpty { null } ?: return null
        return FeedPerson(name, role)
    }

    private fun transcriptOf(p: XmlPullParser): TranscriptLink? {
        val url = attr(p, "url") ?: return null
        val type = attr(p, "type") ?: return null
        return TranscriptLink(url, type, attr(p, "language"), attr(p, "rel"))
    }

    private fun atomLink(p: XmlPullParser, rel: String): String? =
        attr(p, "href")?.takeIf { (attr(p, "rel") ?: "alternate") == rel }

    private fun attr(p: XmlPullParser, name: String): String? =
        p.getAttributeValue(null, name)?.trim()?.ifEmpty { null }

    /** Text content of the current element, including CDATA; nested markup is flattened. */
    private fun text(p: XmlPullParser): String? {
        val out = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (p.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> out.append(p.text)
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> throw FeedException(FeedError.NotAFeed)
            }
        }
        return out.toString().trim().ifEmpty { null }
    }

    /**
     * Calls [onStartTag] for each direct child element. A handler may consume the element (via [text]
     * or [skip]) or leave it; anything it leaves unread is skipped, so nested markup can't leak upward.
     */
    private inline fun forEachChild(p: XmlPullParser, onStartTag: () -> Unit) {
        val depth = p.depth
        while (true) {
            when (p.next()) {
                XmlPullParser.START_TAG -> {
                    onStartTag()
                    if (p.eventType == XmlPullParser.START_TAG && p.depth == depth + 1) skip(p)
                }

                XmlPullParser.END_TAG -> if (p.depth == depth) return

                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    /** Feeds spell well-known namespaces in several ways (case, http/https, old URLs). */
    private fun namespaceOf(p: XmlPullParser): String {
        val ns = p.namespace.lowercase()
        return when {
            ns.isEmpty() -> ""
            "itunes.com/dtds/podcast" in ns -> ITUNES
            "podcastindex" in ns -> PODCAST
            "purl.org/rss/1.0/modules/content" in ns -> CONTENT
            "w3.org/2005/atom" in ns -> ATOM
            else -> ns
        }
    }

    private fun skip(p: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            when (p.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    companion object {
        private const val ITUNES = "http://www.itunes.com/dtds/podcast-1.0.dtd"
        private const val CONTENT = "http://purl.org/rss/1.0/modules/content/"
        private const val PODCAST = "https://podcastindex.org/namespace/1.0"
        private const val ATOM = "http://www.w3.org/2005/Atom"

        private fun defaultParser(): XmlPullParser = XmlPullParserFactory.newInstance().newPullParser()
    }
}
