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
        assertEquals(FeedParser.NOT_A_FEED, error.message)
    }

    @Test
    fun rejectsOtherXml() {
        val error = assertThrows(FeedException::class.java) {
            parser.parse("<?xml version=\"1.0\"?><svg><g/></svg>".byteInputStream())
        }
        assertEquals(FeedParser.NOT_A_FEED, error.message)
    }

    @Test
    fun rejectsEmptyDocument() {
        assertThrows(FeedException::class.java) { parser.parse("".byteInputStream()) }
    }
}
