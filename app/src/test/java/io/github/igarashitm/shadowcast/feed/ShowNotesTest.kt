package io.github.igarashitm.shadowcast.feed

import io.github.igarashitm.shadowcast.feed.ShowNotes.Block
import io.github.igarashitm.shadowcast.feed.ShowNotes.Kind
import io.github.igarashitm.shadowcast.feed.ShowNotes.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShowNotesTest {
    @Test
    fun keepsParagraphsLinksAndStyles() {
        val blocks = ShowNotes.parse(
            """<p>Today: <b>idioms</b> at <i>work</i>.</p>
               <p>Read the <a href="https://example.com/post?a=1&amp;b=2">blog post</a>.</p>""",
        )
        assertEquals(
            listOf(
                Block(
                    listOf(
                        Span("Today: "),
                        Span("idioms", bold = true),
                        Span(" at "),
                        Span("work", italic = true),
                        Span("."),
                    ),
                ),
                Block(
                    listOf(Span("Read the "), Span("blog post", url = "https://example.com/post?a=1&b=2"), Span(".")),
                ),
            ),
            blocks,
        )
    }

    @Test
    fun listsHeadingsAndLineBreaks() {
        val blocks = ShowNotes.parse("<h2>In this episode</h2><ul><li>One</li><li>Two<br/>lines</li></ul>")
        assertEquals(listOf(Kind.Heading, Kind.Bullet, Kind.Bullet), blocks.map { it.kind })
        assertEquals(listOf("In this episode", "One", "Two\nlines"), blocks.map { it.text })
        assertTrue(blocks[0].spans.all { it.bold })
    }

    @Test
    fun dropsScriptsImagesAndUnsafeLinks() {
        val blocks = ShowNotes.parse(
            """<script>track()</script><style>p{}</style><!-- note -->
               <p><img src="https://pixel.example.com/t.gif"/>Hi <a href="javascript:alert(1)">there</a></p>""",
        )
        assertEquals(listOf(Block(listOf(Span("Hi there")))), blocks)
    }

    @Test
    fun plainTextGetsParagraphsAndLinkedUrls() {
        val blocks = ShowNotes.parse("Show notes &amp; links.\n\nMore at https://example.com/show. Thanks!\r\n\r\n  ")
        assertEquals(
            listOf(
                Block(listOf(Span("Show notes & links."))),
                Block(
                    listOf(
                        Span("More at "),
                        Span("https://example.com/show", url = "https://example.com/show"),
                        Span(". Thanks!"),
                    ),
                ),
            ),
            blocks,
        )
    }

    @Test
    fun bareUrlsInsideHtmlAreLinked() {
        val block = ShowNotes.parse("<p>See https://example.com/a, or mail us</p>").single()
        assertEquals("https://example.com/a", block.spans[1].url)
    }

    @Test
    fun emptyNotes() {
        assertEquals(emptyList<Block>(), ShowNotes.parse(null))
        assertEquals(emptyList<Block>(), ShowNotes.parse("  "))
        assertEquals(emptyList<Block>(), ShowNotes.parse("<p> </p><div></div>"))
    }

    @Test
    fun safeUrls() {
        assertEquals("mailto:hi@example.com", ShowNotes.safeUrl(" mailto:hi@example.com "))
        assertEquals("http://example.com", ShowNotes.safeUrl("http://example.com"))
        assertNull(ShowNotes.safeUrl("JavaScript:void(0)"))
        assertNull(ShowNotes.safeUrl("/relative"))
        assertNull(ShowNotes.safeUrl(""))
        assertNull(ShowNotes.safeUrl(null))
    }
}
