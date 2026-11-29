package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.feed.ShowFilters
import io.github.igarashitm.shadowcast.feed.TranscriptLink
import io.github.igarashitm.shadowcast.language.Languages
import org.json.JSONArray
import org.json.JSONObject

/** One paragraph of an untimed transcript, with who says it when the transcript names them. */
data class TranscriptParagraph(val speaker: String?, val text: String)

/**
 * Reads the untimed transcripts podcasts publish through `<podcast:transcript>`: HTML pages and
 * plain text, made by people (The Changelog publishes one for every episode). They have no
 * timings, so they serve as the ASR benchmark's reference (#40) and, synced with the audio by text,
 * later as transcripts (#57).
 *
 * Speakers come from a `<cite>Name:</cite>` before the paragraph (The Changelog's layout) or a
 * "Name:" at its start; the name is kept apart from the words. Markup is dropped, entities decoded,
 * and the Markdown some publishers leave in their HTML (`[text](url)`, `> quotes`, `*emphasis*`)
 * reduced to its text.
 */
object TextTranscript {
    private val UNTIMED = setOf("text/html", "text/plain")

    fun isUntimed(type: String): Boolean = type.substringBefore(';').trim().lowercase() in UNTIMED

    /** The untimed transcript to use for an episode in [language], HTML first; null when the item has none. */
    fun choose(links: List<TranscriptLink>, language: String = Languages.ENGLISH): TranscriptLink? = links
        .filter { isUntimed(it.type) }
        .filter { it.language == null || ShowFilters.baseLanguage(it.language) == language }
        .minByOrNull { if (it.type.lowercase().startsWith("text/html")) 0 else 1 }

    fun parse(type: String, body: String): List<TranscriptParagraph> =
        if (type.lowercase().startsWith("text/html")) parseHtml(body) else parsePlain(body)

    /** [paragraphs] as JSON, to keep a fetched transcript with its episode. */
    fun encode(paragraphs: List<TranscriptParagraph>): String = JSONArray(
        paragraphs.map { p ->
            JSONObject().apply {
                p.speaker?.let { put("speaker", it) }
                put("text", p.text)
            }
        },
    ).toString()

    /** Paragraphs saved by [encode], or null when the data can't be read (fetch again). */
    fun decode(json: String): List<TranscriptParagraph>? = runCatching {
        val array = JSONArray(json)
        (0 until array.length()).map { i ->
            array.getJSONObject(i).let {
                TranscriptParagraph(it.optString("speaker").ifEmpty { null }, it.getString("text"))
            }
        }
    }.getOrNull()

    /** The words of [paragraphs] as one text, without the speakers' names. */
    fun text(paragraphs: List<TranscriptParagraph>): String = paragraphs.joinToString(" ") { it.text }

    fun parseHtml(html: String): List<TranscriptParagraph> {
        val body = html
            .replace(Regex("(?is)<(script|style|head)\\b.*?</\\1\\s*>"), " ")
            .replace(Regex("(?s)<!--.*?-->"), " ")
            .replace(Regex("(?i)<br\\s*/?>"), " ")
        val paragraphs = mutableListOf<TranscriptParagraph>()
        var speaker: String? = null
        for (block in body.split(BLOCK)) {
            val isCite = Regex("(?i)^\\s*<cite\\b").containsMatchIn(block)
            val text = clean(decodeEntities(block.replace(Regex("<[^>]*>"), "")))
            if (text.isEmpty()) continue
            if (isCite) {
                speaker = text.removeSuffix(":").trim().ifEmpty { null }
                continue
            }
            paragraphs += paragraph(text, speaker)
            speaker = null
        }
        return paragraphs
    }

    fun parsePlain(text: String): List<TranscriptParagraph> = text.split(Regex("\\n\\s*\\n|\\r\\n\\s*\\r\\n"))
        .flatMap { block -> block.lines().filter { it.isNotBlank() }.let { lines -> splitBySpeakerLines(lines) } }
        .mapNotNull { raw -> clean(raw).ifEmpty { null }?.let { paragraph(it, null) } }

    /** A paragraph from [text], taking a leading "Name:" as the speaker when none was given. */
    private fun paragraph(text: String, speaker: String?): TranscriptParagraph {
        if (speaker != null) return TranscriptParagraph(speaker, text)
        val match = SPEAKER_PREFIX.find(text) ?: return TranscriptParagraph(null, text)
        return TranscriptParagraph(match.groupValues[1].trim(), text.substring(match.range.last + 1).trim())
    }

    /** Lines that start with "Name:" begin a new paragraph; other lines continue the previous one. */
    private fun splitBySpeakerLines(lines: List<String>): List<String> {
        val out = mutableListOf<StringBuilder>()
        for (line in lines) {
            if (out.isEmpty() || SPEAKER_PREFIX.containsMatchIn(line.trim())) {
                out += StringBuilder(line.trim())
            } else {
                out.last().append(' ').append(line.trim())
            }
        }
        return out.map { it.toString() }
    }

    /** Markdown left in the text reduced to its words, whitespace collapsed. */
    private fun clean(text: String): String = text
        .replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("https?://\\S+"), " ")
        .replace(Regex("(?m)^\\s*>+\\s?"), " ")
        .replace(Regex("[*_`]+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun decodeEntities(text: String): String = Regex("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z]+);").replace(text) { m ->
        val entity = m.groupValues[1]
        when {
            entity.startsWith("#x") -> entity.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
            entity.startsWith("#") -> entity.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) }
            else -> ENTITIES[entity]
        } ?: m.value
    }

    /** Where one block of text ends and the next begins. */
    private val BLOCK =
        Regex(
            "(?i)(?=<(?:p|div|li|h[1-6]|blockquote|cite|tr|section|article)\\b)|</(?:p|div|li|h[1-6]|blockquote|cite|tr)>",
        )

    /** "Jerod Santo:" or "SPEAKER 1:" at the start: a name of a few words, then a colon. */
    private val SPEAKER_PREFIX = Regex("^([A-Z][\\w.'’-]*(?: [A-Z0-9][\\w.'’-]*){0,3}):\\s+")

    private val ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "rsquo" to "’", "lsquo" to "‘", "rdquo" to "”", "ldquo" to "“", "hellip" to "…",
        "mdash" to "—", "ndash" to "–",
    )
}
