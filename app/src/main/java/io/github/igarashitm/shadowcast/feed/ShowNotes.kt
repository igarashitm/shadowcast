package io.github.igarashitm.shadowcast.feed

/**
 * Turns the HTML (or plain text) of show notes into a few styled paragraphs that are safe to show.
 *
 * Only text, links, bold, italics, headings, list items and line breaks survive. Scripts, styles,
 * images and embeds are dropped and never loaded (no tracking pixels), and links keep only http,
 * https and mailto addresses. Plain-text notes get their bare URLs linked.
 */
object ShowNotes {
    data class Span(val text: String, val url: String? = null, val bold: Boolean = false, val italic: Boolean = false)

    enum class Kind { Paragraph, Heading, Bullet }

    data class Block(val spans: List<Span>, val kind: Kind = Kind.Paragraph) {
        val text: String get() = spans.joinToString("") { it.text }
    }

    fun parse(notes: String?): List<Block> {
        if (notes.isNullOrBlank()) return emptyList()
        return if (TAG.containsMatchIn(notes)) Html(notes).blocks() else plain(notes)
    }

    private fun plain(text: String): List<Block> = text.replace("\r\n", "\n").split(Regex("\n\\s*\n"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { Block(linkify(Span(FeedText.decodeEntities(it)))) }

    private class Html(source: String) {
        private val html = source.replace(COMMENT, "").replace(HIDDEN, "")
        private val blocks = ArrayList<Block>()
        private var spans = ArrayList<Span>()
        private var kind = Kind.Paragraph
        private var bold = 0
        private var italic = 0
        private val links = ArrayList<String?>()

        fun blocks(): List<Block> {
            for (m in TOKEN.findAll(html)) {
                val text = m.groups[4]?.value
                if (text != null) {
                    text(FeedText.decodeEntities(text).replace(WHITESPACE, " "))
                } else {
                    tag(m.groupValues[2].lowercase(), closing = m.groupValues[1] == "/", attrs = m.groupValues[3])
                }
            }
            flush()
            return blocks
        }

        private fun tag(name: String, closing: Boolean, attrs: String) {
            when (name) {
                "br" -> text("\n")

                "p", "div", "ul", "ol", "blockquote", "table", "tr", "section", "article" -> flush()

                "li" -> {
                    flush()
                    if (!closing) kind = Kind.Bullet
                }

                "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    flush()
                    if (!closing) kind = Kind.Heading
                }

                "b", "strong" -> bold = (bold + if (closing) -1 else 1).coerceAtLeast(0)

                "i", "em" -> italic = (italic + if (closing) -1 else 1).coerceAtLeast(0)

                "a" -> if (closing) {
                    links.removeLastOrNull()
                } else {
                    links +=
                        safeUrl(HREF.find(attrs)?.groupValues?.get(1))
                }
            }
        }

        private fun text(value: String) {
            if (value.isEmpty()) return
            val span = Span(value, links.lastOrNull(), bold > 0 || kind == Kind.Heading, italic > 0)
            spans += if (span.url == null) linkify(span) else listOf(span)
        }

        private fun flush() {
            val merged = merge(spans)
            val trimmed = trim(merged)
            if (trimmed.isNotEmpty()) blocks += Block(trimmed, kind)
            spans = ArrayList()
            kind = Kind.Paragraph
        }
    }

    private fun merge(spans: List<Span>): List<Span> {
        val out = ArrayList<Span>()
        for (span in spans) {
            val last = out.lastOrNull()
            if (last != null && last.url == span.url && last.bold == span.bold && last.italic == span.italic) {
                out[out.size - 1] = last.copy(text = last.text + span.text)
            } else {
                out += span
            }
        }
        return out.map { it.copy(text = it.text.replace(Regex(" *\n *"), "\n").replace(Regex(" {2,}"), " ")) }
    }

    private fun trim(spans: List<Span>): List<Span> {
        val list = spans.toMutableList()
        while (list.isNotEmpty() && list.first().text.isBlank()) list.removeAt(0)
        while (list.isNotEmpty() && list.last().text.isBlank()) list.removeAt(list.size - 1)
        if (list.isEmpty()) return list
        list[0] = list[0].copy(text = list[0].text.trimStart())
        list[list.size - 1] = list.last().copy(text = list.last().text.trimEnd())
        return list
    }

    private fun linkify(span: Span): List<Span> {
        val out = ArrayList<Span>()
        var at = 0
        for (m in BARE_URL.findAll(span.text)) {
            val url = m.value.trimEnd('.', ',', ')', ';', ':', '!', '?', '"', '\'')
            if (m.range.first > at) out += span.copy(text = span.text.substring(at, m.range.first))
            out += span.copy(text = url, url = url)
            at = m.range.first + url.length
        }
        if (at < span.text.length) out += span.copy(text = span.text.substring(at))
        return out
    }

    /** Only web and mail links; `javascript:` and other schemes are dropped. */
    internal fun safeUrl(href: String?): String? {
        val url = href?.let { FeedText.decodeEntities(it).trim() }?.ifEmpty { null } ?: return null
        val scheme = url.substringBefore(':', "").lowercase()
        return url.takeIf { scheme == "http" || scheme == "https" || scheme == "mailto" }
    }

    private val TAG = Regex("<\\s*/?\\s*[a-zA-Z][^>]*>")
    private val TOKEN = Regex("<\\s*(/?)\\s*([a-zA-Z][a-zA-Z0-9]*)([^>]*)>|([^<]+)")
    private val COMMENT = Regex("(?s)<!--.*?-->")
    private val HIDDEN = Regex("(?is)<(script|style|iframe|object|svg|noscript)\\b.*?</\\1\\s*>")
    private val HREF = Regex("(?i)href\\s*=\\s*[\"']([^\"']*)[\"']")
    private val WHITESPACE = Regex("\\s+")
    private val BARE_URL = Regex("https?://[^\\s<>\"]+")
}
