package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.feed.TranscriptLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTranscriptTest {
    private val changelog = """
        <!DOCTYPE html>
        <html><head><title>Transcript for Changelog News #181</title><style>p { color: red }</style></head>
        <body>
            <cite>Jerod Santo:</cite>
            <p>What up, nerds? I&#39;m Jerod and this is Changelog News.

        OpenClaw creator, Peter Steinberger, announced that he&#39;s joining OpenAI &quot;to work on agents.&quot;</p>
            <cite>Break:</cite>
            <p></p>
            <cite>Jerod Santo:</cite>
            <p>[ZeroClaw is &quot;claw done right&quot;](https://github.com/zeroclaw-labs/zeroclaw)

        &gt; Zero overhead. Runs on *$10* hardware with &lt;5MB RAM.</p>
            <cite>Benn Stancil:</cite>
            <p>Yeah, for <b>sure</b>.<br>Thanks for <a href="https://x.example">having</a> me.</p>
        </body></html>
    """.trimIndent()

    @Test
    fun readsChangelogPagesWithSpeakersApartFromTheWords() {
        val paragraphs = TextTranscript.parseHtml(changelog)

        assertEquals(listOf("Jerod Santo", "Jerod Santo", "Benn Stancil"), paragraphs.map { it.speaker })
        assertEquals(
            "What up, nerds? I'm Jerod and this is Changelog News. OpenClaw creator, Peter Steinberger, " +
                "announced that he's joining OpenAI \"to work on agents.\"",
            paragraphs[0].text,
        )
        assertEquals(
            "ZeroClaw is \"claw done right\" Zero overhead. Runs on $10 hardware with <5MB RAM.",
            paragraphs[1].text,
        )
        assertEquals("Yeah, for sure. Thanks for having me.", paragraphs[2].text)
        assertFalse(TextTranscript.text(paragraphs).contains("Jerod Santo"))
        assertFalse(TextTranscript.text(paragraphs).contains("color"))
    }

    @Test
    fun nameColonPrefixesAndNestedTagsInOtherHtml() {
        val html = "<div><p><strong>Linda:</strong> Hello <em>and <span>welcome</span></em>&nbsp;back&hellip;</p>" +
            "<p>No speaker here &#x2014; just text &amp; more.</p><!-- comment --></div>"
        val paragraphs = TextTranscript.parseHtml(html)

        assertEquals(TranscriptParagraph("Linda", "Hello and welcome back…"), paragraphs[0])
        assertEquals(TranscriptParagraph(null, "No speaker here — just text & more."), paragraphs[1])
        assertEquals(2, paragraphs.size)
    }

    @Test
    fun plainTextSplitsAtBlankLinesAndSpeakerLines() {
        val text = "Linda: Hello there,\nhow are you?\nSam: Fine, thanks.\n\nAnd then we went home.\n"
        assertEquals(
            listOf(
                TranscriptParagraph("Linda", "Hello there, how are you?"),
                TranscriptParagraph("Sam", "Fine, thanks."),
                TranscriptParagraph(null, "And then we went home."),
            ),
            TextTranscript.parsePlain(text),
        )
        assertEquals(TextTranscript.parsePlain(text), TextTranscript.parse("text/plain; charset=utf-8", text))
    }

    @Test
    fun choosesEnglishUntimedTranscriptsHtmlFirst() {
        val html = TranscriptLink("https://x/t.html", "text/html", null, null)
        val plain = TranscriptLink("https://x/t.txt", "text/plain", "en", null)
        val japanese = TranscriptLink("https://x/ja.html", "text/html", "ja", null)
        val vtt = TranscriptLink("https://x/t.vtt", "text/vtt", null, null)

        assertEquals(html, TextTranscript.choose(listOf(plain, html, vtt)))
        assertEquals(plain, TextTranscript.choose(listOf(japanese, plain)))
        assertNull(TextTranscript.choose(listOf(vtt, japanese)))
        assertTrue(TextTranscript.isUntimed("TEXT/HTML; charset=utf-8"))
        assertFalse(TextTranscript.isUntimed("text/vtt"))
    }

    @Test
    fun paragraphsRoundTripForTheCache() {
        val paragraphs =
            listOf(TranscriptParagraph("Jerod Santo", "Hello \"there\"."), TranscriptParagraph(null, "No speaker."))
        assertEquals(paragraphs, TextTranscript.decode(TextTranscript.encode(paragraphs)))
        assertNull(TextTranscript.decode("not json"))
    }
}
