package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.feed.ShowFilters
import io.github.igarashitm.shadowcast.feed.TranscriptLink
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.language.Sentences
import io.github.igarashitm.shadowcast.language.Words
import org.json.JSONObject

/** One timed line of a publisher transcript: a subtitle cue, or a JSON segment (often one word). */
data class Cue(val startMs: Long, val endMs: Long, val text: String, val speaker: String? = null)

/**
 * Reads the transcripts podcasts publish through `<podcast:transcript>` (Podcasting 2.0): WebVTT,
 * SRT and the JSON format. HTML and plain-text transcripts have no timings and are not used.
 *
 * Subtitle cues become segments with their words spread over the cue the same way as for recognized
 * phrases; JSON segments are usually single words with measured times, which are kept and grouped
 * into sentences.
 *
 * Speakers come from WebVTT voice tags (`<v Linda>`), a `NAME:` prefix at the start of a cue, or the
 * JSON `speaker` field. A cue without one continues the previous speaker's turn, since subtitles
 * usually name the speaker only when it changes.
 */
object PublisherTranscript {
    enum class Format(val label: String) { JSON("JSON"), VTT("WebVTT"), SRT("SRT") }

    /** The source label saved with a transcript, e.g. "Publisher (WebVTT)". */
    fun engine(format: Format): String = "$PUBLISHER (${format.label})"

    fun isFromPublisher(engine: String?): Boolean = engine?.startsWith(PUBLISHER) == true

    /** The label of an untimed publisher transcript timed by on-device recognition (#57). */
    const val TIMED_ON_DEVICE = "Publisher (timed on device)"

    /** A publisher transcript with the feed's own timings, which inserted ads can shift (#56). */
    fun isTimedByPublisher(engine: String?): Boolean = isFromPublisher(engine) && engine != TIMED_ON_DEVICE

    /**
     * The format named in a saved label of a publisher transcript with its own timings ("WebVTT"
     * for "Publisher (WebVTT)"), so the player can word the rest in the device's language (#64).
     */
    fun formatLabel(engine: String?): String? =
        engine?.takeIf(::isTimedByPublisher)?.removePrefix("$PUBLISHER (")?.removeSuffix(")")

    fun formatOf(type: String): Format? = when (type.substringBefore(';').trim().lowercase()) {
        "application/json" -> Format.JSON
        "text/vtt" -> Format.VTT
        "application/x-subrip", "application/srt", "text/srt" -> Format.SRT
        else -> null
    }

    /**
     * The transcript to use for an episode in [language]: a timed format in that language (or no
     * stated language), preferring JSON (word timings) over WebVTT over SRT. Null when none fits.
     */
    fun choose(links: List<TranscriptLink>, language: String = Languages.ENGLISH): TranscriptLink? = links
        .filter { formatOf(it.type) != null }
        .filter { it.language == null || ShowFilters.baseLanguage(it.language) == language }
        .minByOrNull { formatOf(it.type)?.ordinal ?: Int.MAX_VALUE }

    fun parse(format: Format, text: String): List<Cue> = when (format) {
        Format.JSON -> parseJson(text)
        Format.VTT, Format.SRT -> parseSubtitles(text)
    }

    /**
     * Builds transcript segments from [cues] in [language]; throws if there's nothing usable.
     * Japanese cues get spaces between their words ([Words.spaced], #61).
     */
    fun toSegments(format: Format, cues: List<Cue>, language: String = Languages.ENGLISH): List<TranscriptSegment> {
        val sorted = cues.filter { it.text.isNotBlank() }.sortedBy { it.startMs }
            .map { if (Words.unspaced(language)) it.copy(text = Words.spaced(it.text, language)) else it }
        require(sorted.isNotEmpty()) { "The transcript has no timed text" }
        val groups = if (format == Format.JSON) sentences(sorted) else sorted.map { listOf(it) }
        val segments = ArrayList<TranscriptSegment>()
        var wordIndex = 0
        var speaker: String? = null
        for (group in groups) {
            speaker = group.first().speaker ?: speaker
            val segmentIndex = segments.size
            val words = group.flatMap { cue -> timedWords(cue) }.map { (text, startMs) ->
                TranscriptWord(wordIndex++, text, startMs, segmentIndex)
            }
            if (words.isEmpty()) continue
            val endMs = maxOf(group.maxOf { it.endMs }, words.last().startMs)
            segments += TranscriptSegment(segmentIndex, words.first().startMs, endMs, words, speaker)
        }
        return segments
    }

    private fun timedWords(cue: Cue): List<Pair<String, Long>> {
        val end = maxOf(cue.endMs, cue.startMs)
        return WordTimingEstimator.estimate(cue.text, cue.startMs, cue.startMs, end, emptyList()).words
    }

    /** Joins word-level JSON segments into sentences: at end punctuation, a long pause or a new speaker. */
    private fun sentences(cues: List<Cue>): List<List<Cue>> {
        val groups = ArrayList<List<Cue>>()
        var current = ArrayList<Cue>()
        var words = 0
        for (cue in cues) {
            val last = current.lastOrNull()
            val breakHere = last != null && (
                cue.speaker != last.speaker ||
                    cue.startMs - last.endMs > SENTENCE_PAUSE_MS ||
                    words >= MAX_SENTENCE_WORDS
                )
            if (breakHere) {
                groups += current
                current = ArrayList()
                words = 0
            }
            current += cue
            words += WordTimingEstimator.tokenize(cue.text).size
            if (Sentences.ends(cue.text.trimEnd())) {
                groups += current
                current = ArrayList()
                words = 0
            }
        }
        if (current.isNotEmpty()) groups += current
        return groups
    }

    private fun parseJson(text: String): List<Cue> {
        val segments = JSONObject(text).getJSONArray("segments")
        return (0 until segments.length()).map { i ->
            val s = segments.getJSONObject(i)
            Cue(
                startMs = (s.getDouble("startTime") * 1000).toLong(),
                endMs = (s.optDouble("endTime", s.getDouble("startTime")) * 1000).toLong(),
                text = s.optString("body"),
                speaker = s.optString("speaker").ifBlank { null },
            )
        }
    }

    /** WebVTT and SRT: blocks separated by blank lines, each with a `start --> end` line and text. */
    private fun parseSubtitles(text: String): List<Cue> {
        val cues = ArrayList<Cue>()
        val blocks = text.replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n\\s*\n"))
        for (block in blocks) {
            val lines = block.lines()
            val timing = lines.indexOfFirst { "-->" in it }
            if (timing < 0) continue
            val (start, end) = lines[timing].split("-->").map { it.trim().substringBefore(' ') }
            val startMs = timestampMs(start) ?: continue
            val endMs = timestampMs(end) ?: startMs
            val body = lines.drop(timing + 1).filter { it.isNotBlank() }.joinToString(" ")
            val voice = VOICE.find(body)?.groupValues?.get(1)?.trim()
            var plain = TAG.replace(body, "").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&nbsp;", " ").trim()
            var speaker = voice
            if (speaker == null) {
                SPEAKER_PREFIX.find(plain)?.let { m ->
                    speaker = m.groupValues[1].trim()
                    plain = plain.substring(m.range.last + 1).trim()
                }
            }
            cues += Cue(startMs, endMs, plain, speaker?.ifBlank { null })
        }
        return cues
    }

    /** `hh:mm:ss.mmm`, `mm:ss.mmm` or SRT's `hh:mm:ss,mmm`. */
    internal fun timestampMs(value: String): Long? {
        val parts = value.replace(',', '.').split(':')
        if (parts.size !in 2..3) return null
        val seconds = parts.last().toDoubleOrNull() ?: return null
        val minutes = parts[parts.size - 2].toLongOrNull() ?: return null
        val hours = if (parts.size == 3) parts[0].toLongOrNull() ?: return null else 0L
        return (hours * 3_600 + minutes * 60) * 1_000 + Math.round(seconds * 1_000)
    }

    private const val PUBLISHER = "Publisher"
    private const val SENTENCE_PAUSE_MS = 1_200L
    private const val MAX_SENTENCE_WORDS = 30
    private val VOICE = Regex("<v(?:\\.[^ >]*)?\\s+([^>]+)>")
    private val TAG = Regex("<[^>]*>")

    /** A cue starting with a speaker name, e.g. `LINDA:` or `Sam Smith:`; at most three words. */
    private val SPEAKER_PREFIX = Regex("^((?:[A-Z][\\w.'-]*)(?: [A-Z][\\w.'-]*){0,2}|[A-Z0-9_]+):\\s")
}
