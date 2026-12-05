package io.github.igarashitm.shadowcast.feed

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.kxml2.io.KXmlParser

class FeedParserTest {
    private val parser = FeedParser { KXmlParser() }

    private fun parse(name: String): ParsedFeed =
        checkNotNull(javaClass.getResourceAsStream("/feeds/$name")) { "missing fixture $name" }.use { parser.parse(it) }

    private fun millis(iso: String) = Instant.parse(iso).toEpochMilli()

    @Test
    fun parsesPodcastChannel() {
        val feed = parse("rss-podcast.xml")
        assertEquals("Shadow Practice", feed.title)
        assertEquals("Linda & Sam", feed.author)
        assertEquals("Everyday English, <b>one sentence</b> at a time.", feed.description)
        assertEquals("https://example.com/shadow-practice", feed.link)
        assertEquals("https://example.com/art.jpg", feed.artworkUrl)
        assertEquals(3, feed.episodes.size)
        assertEquals(listOf("Education", "Language Learning"), feed.categories)
        assertEquals("en-US", feed.language)
    }

    @Test
    fun parsesFullItem() {
        val episode = parse("rss-podcast.xml").episodes[0]
        assertEquals("sp-0042", episode.guid)
        assertEquals("Idioms at work", episode.title)
        assertEquals("<p>Long <i>notes</i></p>", episode.description)
        assertEquals("https://example.com/ep42-chapters.json", episode.chaptersUrl)
        assertEquals(millis("2026-11-25T06:00:00Z"), episode.publishedAt)
        assertEquals(3_723_000L, episode.durationMs)
        assertEquals(Enclosure("https://cdn.example.com/ep42.mp3", "audio/mpeg", 12_345_678L), episode.enclosure)
        assertEquals("https://example.com/ep42.jpg", episode.artworkUrl)
        assertEquals(
            listOf(
                TranscriptLink("https://example.com/ep42.vtt", "text/vtt", "en", null),
                TranscriptLink("https://example.com/ep42.srt", "application/x-subrip", null, "captions"),
            ),
            episode.transcripts,
        )
        assertEquals("guid:sp-0042", episode.key)
    }

    @Test
    fun keysEpisodesWithoutGuidByAudioUrl() {
        val episode = parse("rss-podcast.xml").episodes[1]
        assertNull(episode.guid)
        assertEquals(millis("2026-11-03T19:30:00Z"), episode.publishedAt)
        assertEquals(2_730_000L, episode.durationMs)
        assertNull(episode.enclosure?.lengthBytes)
        assertEquals("url:https://cdn.example.com/ep41.m4a", episode.key)
    }

    @Test
    fun keepsItemsWithoutAudio() {
        val trailer = parse("rss-podcast.xml").episodes[2]
        assertEquals("Trailer", trailer.title)
        assertEquals("Coming soon", trailer.description)
        assertNull(trailer.enclosure)
        assertNull(trailer.publishedAt)
    }

    @Test
    fun toleratesMessyFeeds() {
        val feed = parse("rss-messy.xml")
        assertEquals("Messy   Feed", feed.title)
        assertEquals("Only a summary", feed.description)
        val (first, second) = feed.episodes
        assertEquals("Title only in iTunes", first.title)
        assertEquals(millis("2026-11-05T13:15:00Z"), first.publishedAt)
        assertEquals(2_730_000L, first.durationMs)
        assertEquals(Enclosure("http://example.com/a.mp3", "audio/mpeg", null), first.enclosure)
        assertNull(second.publishedAt)
        assertNull(second.durationMs)
        assertEquals("http://example.com/b.mp3", second.enclosure?.url)
    }

    @Test
    fun parsesPersonsOnTheChannelAndItems() {
        val feed = parser.parse(
            """
            <rss version="2.0" xmlns:podcast="https://podcastindex.org/namespace/1.0">
              <channel>
                <title>Show</title>
                <podcast:person role="host" href="https://example.com/a">Alex  Example</podcast:person>
                <podcast:person>Blair Sample</podcast:person>
                <podcast:person role="Host">Alex  Example</podcast:person>
                <podcast:person role="guest">   </podcast:person>
                <item>
                  <title>One</title>
                  <podcast:person role="Guest" group="cast">Casey Guest</podcast:person>
                </item>
                <item><title>Two</title></item>
              </channel>
            </rss>
            """.trimIndent().byteInputStream(),
        )
        assertEquals(listOf(FeedPerson("Alex Example", "host"), FeedPerson("Blair Sample", "host")), feed.persons)
        assertEquals(listOf(FeedPerson("Casey Guest", "guest")), feed.episodes[0].persons)
        assertEquals(emptyList<FeedPerson>(), feed.episodes[1].persons)
    }

    @Test
    fun personsRoundTripThroughTheirColumn() {
        val persons = listOf(FeedPerson("Alex Example"), FeedPerson("Casey Guest", "guest"))
        assertEquals(persons, FeedPerson.decode(FeedPerson.encode(persons)))
        assertNull(FeedPerson.encode(emptyList()))
        assertEquals(emptyList<FeedPerson>(), FeedPerson.decode(null))
        assertEquals(listOf(FeedPerson("Ok")), FeedPerson.decode("broken\n\tno role\nhost\t\nhost\tOk"))
    }

    @Test
    fun parsesAtom() {
        val feed = parse("atom-podcast.xml")
        assertEquals("Atom Cast", feed.title)
        assertEquals("Ada", feed.author)
        assertEquals("An Atom podcast", feed.description)
        assertEquals("https://example.com/", feed.link)
        assertEquals("https://example.com/logo.png", feed.artworkUrl)
        val entry = feed.episodes.single()
        assertEquals("urn:uuid:1225c695", entry.guid)
        assertEquals(millis("2026-11-19T01:00:00Z"), entry.publishedAt)
        assertEquals(600_000L, entry.durationMs)
        assertEquals(Enclosure("https://example.com/first.mp3", "audio/mpeg", 1000L), entry.enclosure)
    }

    @Test
    fun rejectsHtmlPages() {
        val error = assertThrows(FeedException::class.java) { parse("not-a-feed.html") }
        assertEquals(FeedError.NotAFeed, error.reason)
    }

    @Test
    fun rejectsOtherXml() {
        val error = assertThrows(FeedException::class.java) {
            parser.parse("<?xml version=\"1.0\"?><svg><g/></svg>".byteInputStream())
        }
        assertEquals(FeedError.NotAFeed, error.reason)
    }

    @Test
    fun rejectsEmptyDocument() {
        assertThrows(FeedException::class.java) { parser.parse("".byteInputStream()) }
    }

    private fun parseText(xml: String): ParsedFeed = parser.parse(xml.byteInputStream())

    private fun rss(channel: String) = """<?xml version="1.0"?>
        <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"
             xmlns:podcast="https://podcastindex.org/namespace/1.0"><channel>$channel</channel></rss>"""

    @Test
    fun rejectsMalformedXml() {
        val error = assertThrows(FeedException::class.java) { parseText("<rss><channel><title>Cut</channel>") }
        assertEquals(FeedError.NotAFeed, error.reason)
    }

    @Test
    fun rejectsRssWithoutAChannel() {
        val error = assertThrows(FeedException::class.java) { parseText("<rss version=\"2.0\"><item/></rss>") }
        assertEquals(FeedError.NotAFeed, error.reason)
    }

    @Test
    fun rejectsAFeedThatEndsInsideAnElement() {
        val error = assertThrows(FeedException::class.java) { parseText("<rss><channel><title>Cut off") }
        assertEquals(FeedError.NotAFeed, error.reason)
    }

    @Test
    fun theRssImageIsTheArtworkWithoutAnItunesImage() {
        val feed =
            parseText(
                rss("<title>Plain</title><image><title>Logo</title><url>https://example.com/logo.png</url></image>"),
            )
        assertEquals("https://example.com/logo.png", feed.artworkUrl)
    }

    @Test
    fun markupInsideATitleIsFlattenedToItsText() {
        val feed = parseText(rss("<title>Shadow <b>Practice</b></title>"))
        assertEquals("Shadow Practice", feed.title)
    }

    @Test
    fun transcriptLinksWithoutAUrlOrTypeAreDropped() {
        val episode = parseText(
            rss(
                """<item><title>One</title>
                <podcast:transcript url="https://example.com/1.vtt"/>
                <podcast:transcript type="text/vtt"/>
                <podcast:transcript url="https://example.com/1.srt" type="application/x-subrip" language="en"/>
                </item>""",
            ),
        ).episodes.single()
        assertEquals(
            listOf(TranscriptLink("https://example.com/1.srt", "application/x-subrip", "en", null)),
            episode.transcripts,
        )
    }

    @Test
    fun atomFeedsFallBackToItunesAuthorAndImages() {
        val feed = parseText(
            """<?xml version="1.0"?>
            <feed xmlns="http://www.w3.org/2005/Atom" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
              <title>Atom Cast</title>
              <itunes:author>Linda</itunes:author>
              <itunes:image href="https://example.com/cover.jpg"/>
              <entry>
                <id>e1</id>
                <title>First</title>
                <itunes:duration>1:05</itunes:duration>
                <itunes:image href="https://example.com/e1.jpg"/>
              </entry>
            </feed>""",
        )
        assertEquals("Linda", feed.author)
        assertEquals("https://example.com/cover.jpg", feed.artworkUrl)
        val entry = feed.episodes.single()
        assertEquals(65_000L, entry.durationMs)
        assertEquals("https://example.com/e1.jpg", entry.artworkUrl)
        assertNull(entry.enclosure)
    }
}
