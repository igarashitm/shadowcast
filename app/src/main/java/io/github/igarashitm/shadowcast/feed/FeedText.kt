package io.github.igarashitm.shadowcast.feed

/** Turns the HTML that feeds put in descriptions into plain text for list previews. */
object FeedText {
    private val entities = mapOf(
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\"",
        "apos" to "'",
        "nbsp" to " ",
        "rsquo" to "’",
        "lsquo" to "‘",
        "rdquo" to "”",
        "ldquo" to "“",
        "mdash" to "—",
        "ndash" to "–",
        "hellip" to "…",
    )
    private val blockTags = Regex("(?i)<\\s*(br|/p|/div|/li|/h[1-6])\\b[^>]*>")
    private val tags = Regex("<[^>]*>")
    private val entity = Regex("&(#x?[0-9a-fA-F]+|[a-zA-Z]+);")

    fun plain(html: String?): String {
        if (html.isNullOrBlank()) return ""
        val text = html.replace(blockTags, "\n").replace(tags, "").replace(entity) { decode(it) }
        return text.lines().map { it.replace(Regex("[ \\t\\u00A0]+"), " ").trim() }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    /** Replaces HTML entities such as `&amp;` and `&#8217;` with the characters they stand for. */
    fun decodeEntities(text: String): String = text.replace(entity) { decode(it) }

    private fun decode(match: MatchResult): String {
        val name = match.groupValues[1]
        val code = when {
            name.startsWith("#x", ignoreCase = true) -> name.drop(2).toIntOrNull(16)
            name.startsWith("#") -> name.drop(1).toIntOrNull()
            else -> return entities[name] ?: match.value
        }
        return code?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: match.value
    }
}
