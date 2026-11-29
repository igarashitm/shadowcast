package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import java.util.Locale

/**
 * A reference transcript the owner wrote for part of an episode (#60), for real conversational
 * audio no publisher transcribes (the first is a Rebuild excerpt in Japanese). It's a plain text
 * file, kept wherever the owner picked it and read only from there:
 *
 * ```
 * # convention: loanwords in katakana
 * [20:00.0] 宮川: 今日はですね、…
 * [20:04.3] Speaker 2: はい。
 * # end: 30:00.0
 * ```
 *
 * One phrase per line. A leading `[m:ss.s]` (or `[h:mm:ss.s]`) time is optional; the first time
 * and `# end:` set the span the benchmark runs on. A leading "Name: " (or "Name：") gives the
 * speaker, which also serves the Speaker report as ground truth for real voices. Other lines
 * starting with "#" are comments; `# convention:` lines are copied into the report's header.
 * [draft] writes this format from an engine's output, for the owner to correct.
 */
data class UserReference(val lines: List<Line>, val conventions: List<String>, val endMs: Long?) {
    data class Line(val startMs: Long?, val speaker: String?, val text: String)

    val text: String get() = lines.joinToString(" ") { it.text }

    /** Where the reference starts in the episode, from its first time, or null when it has none. */
    val startMs: Long? get() = lines.firstNotNullOfOrNull { it.startMs }

    /** The span's end: `# end:`, else a little after the last timed line. */
    val spanEndMs: Long? get() = endMs ?: lines.lastOrNull { it.startMs != null }?.startMs?.plus(LAST_LINE_MS)

    /**
     * Who speaks when, for the Speaker report: each timed line with a speaker lasts until the
     * next timed line (or the span's end). Empty when the owner wrote no speakers or times.
     */
    fun speakerSegments(): List<TranscriptSegment> {
        val timed = lines.filter { it.startMs != null }
        return timed.mapIndexedNotNull { i, line ->
            val speaker = line.speaker ?: return@mapIndexedNotNull null
            val start = requireNotNull(line.startMs)
            val end = timed.getOrNull(i + 1)?.startMs ?: spanEndMs ?: (start + LAST_LINE_MS)
            TranscriptSegment(i, start, end, emptyList(), speaker = speaker)
        }
    }

    companion object {
        private const val LAST_LINE_MS = 10_000L
        private const val BOM = "\uFEFF"
        private val TIME = Regex("""^\[(?:(\d+):)?(\d{1,2}):(\d{1,2}(?:\.\d+)?)]\s*""")

        /** "Name: " (an ASCII colon needs a space after it, so "10:30" isn't a name) or "Name：". */
        private val SPEAKER = Regex("""^([^\s:：\d#\[][^:：]{0,23}?)(?::\s+|：\s*)(.+)$""")

        fun parse(content: String): UserReference {
            val lines = mutableListOf<Line>()
            val conventions = mutableListOf<String>()
            var end: Long? = null
            for (raw in content.lineSequence()) {
                val line = raw.removePrefix(BOM).trim()
                if (line.isEmpty()) continue
                if (line.startsWith("#")) {
                    val comment = line.removePrefix("#").trim()
                    when {
                        comment.startsWith("convention:", ignoreCase = true) ->
                            if (comment.substringAfter(':').isNotBlank()) conventions += comment

                        comment.startsWith("end:", ignoreCase = true) ->
                            end = time(comment.substringAfter(':').trim().let { "[$it]" })?.first
                    }
                    continue
                }
                val timed = time(line)
                val rest = timed?.let { line.substring(it.second) } ?: line
                val speaker = SPEAKER.find(rest)
                val text = (speaker?.groupValues?.get(2) ?: rest).trim()
                if (text.isNotEmpty()) lines += Line(timed?.first, speaker?.groupValues?.get(1)?.trim(), text)
            }
            return UserReference(lines, conventions, end)
        }

        /** The time at the start of [line] in ms and the length of its prefix, or null. */
        private fun time(line: String): Pair<Long, Int>? {
            val match = TIME.find(line) ?: return null
            val hours = match.groupValues[1].toLongOrNull() ?: 0
            val minutes = match.groupValues[2].toLong()
            val seconds = match.groupValues[3].toDouble()
            return ((hours * 3_600 + minutes * 60) * 1_000 + (seconds * 1_000).toLong()) to match.value.length
        }

        /** [ms] as written in a reference file: "12:34.5", or "1:02:03.4" past an hour. */
        fun formatTime(ms: Long): String {
            val tenths = ms / 100
            val seconds = tenths / 10
            val h = seconds / 3_600
            val m = seconds / 60 % 60
            val s = seconds % 60
            return if (h > 0) {
                String.format(Locale.US, "%d:%02d:%02d.%d", h, m, s, tenths % 10)
            } else {
                String.format(Locale.US, "%d:%02d.%d", m, s, tenths % 10)
            }
        }

        /** A draft reference from [engine]'s [phrases] up to [endMs], for the owner to correct. */
        fun draft(engine: String, phrases: List<AsrBenchmarkReport.PhraseTiming>, endMs: Long): String = buildString {
            appendLine("# Draft reference from $engine. Correct the text; keep the [time] at the start of each line.")
            appendLine("# Optionally start a line with a speaker (\"Name: \"), and say how you wrote things:")
            appendLine("# convention: ")
            for (phrase in phrases) {
                if (phrase.text.isBlank()) continue
                appendLine("[${formatTime(phrase.startMs)}] ${phrase.text.trim()}")
            }
            appendLine("# end: ${formatTime(endMs)}")
        }
    }
}
