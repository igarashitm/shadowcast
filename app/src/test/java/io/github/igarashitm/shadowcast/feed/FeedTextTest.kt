package io.github.igarashitm.shadowcast.feed

import org.junit.Assert.assertEquals
import org.junit.Test

class FeedTextTest {
    @Test
    fun stripsTagsAndKeepsParagraphs() {
        assertEquals(
            "Hello world\nSecond line\n\nNext paragraph",
            FeedText.plain("<p>Hello <b>world</b><br/>Second   line</p><p></p><p>Next paragraph</p>"),
        )
    }

    @Test
    fun decodesEntities() {
        assertEquals(
            "Tom & Jerry’s “show” — A<B é 😀",
            FeedText.plain("Tom &amp; Jerry&rsquo;s &ldquo;show&rdquo; &mdash; A&lt;B &#233; &#x1F600;"),
        )
    }

    @Test
    fun leavesUnknownEntitiesAlone() {
        assertEquals("&bogus; &#xZZ;", FeedText.plain("&bogus; &#xZZ;"))
    }

    @Test
    fun handlesEmpty() {
        assertEquals("", FeedText.plain(null))
        assertEquals("", FeedText.plain("  "))
    }
}
