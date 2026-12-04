package io.github.igarashitm.shadowcast.feed

import io.github.igarashitm.shadowcast.net.Cleartext
import java.net.URI
import java.net.URISyntaxException

/** Turns what a user pastes as a feed address into a URL Shadowcast can fetch. */
object FeedUrls {
    private val podcastSchemes = setOf("feed", "itpc", "pcast", "podcast", "podcasts")

    /**
     * Accepts `feed:`/`itpc:`/`pcast:` links and addresses without a scheme. Plain `http` is upgraded
     * to `https`: Android blocks unencrypted connections by default and Shadowcast keeps that, so an
     * http-only server fails with a clear message instead of silently going over cleartext. Hosts
     * [Cleartext] permits (none in release builds) keep `http`.
     *
     * Returns `null` when the text can't be a web address at all.
     */
    fun normalize(input: String, cleartextPermitted: (String) -> Boolean = Cleartext.permitted): String? {
        var text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val scheme = text.substringBefore(':', "").lowercase()
        if (scheme in podcastSchemes) {
            text = text.substringAfter(':').removePrefix("//")
            if (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) {
                return normalize(text, cleartextPermitted)
            }
            text = "https://$text"
        } else if (!text.contains("://")) {
            text = "https://$text"
        }
        val uri = try {
            URI(text)
        } catch (_: URISyntaxException) {
            return null
        }
        val host = uri.host?.takeIf { it.contains('.') || it == "localhost" } ?: return null
        return when (uri.scheme?.lowercase()) {
            "https" -> uri.toString()

            "http" -> if (cleartextPermitted(host)) {
                uri.toString()
            } else {
                URI("https", uri.userInfo, host, uri.port, uri.path, uri.query, uri.fragment).toString()
            }

            else -> null
        }
    }

    /**
     * What the debug log may say about a feed [address]: its host only. Private feeds carry a
     * personal token in the path or query string, and the log is shared when reporting problems.
     */
    fun forLog(address: String): String {
        val host = normalize(address, cleartextPermitted = { true })?.let {
            try {
                URI(it).host
            } catch (_: URISyntaxException) {
                null
            }
        }
        return host ?: "an address"
    }
}
