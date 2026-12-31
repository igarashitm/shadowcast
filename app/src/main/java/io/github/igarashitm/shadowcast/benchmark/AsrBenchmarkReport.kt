package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.transcript.TextUnits
import io.github.igarashitm.shadowcast.transcript.TimedWord
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

/**
 * The results of running speech recognition engines over the same audio (the Debug screen's
 * "ASR benchmark", #40), formatted to paste into an issue.
 */
data class AsrBenchmarkReport(
    /** What was transcribed, e.g. "test podcast" or the episode title with the minutes used. */
    val audio: String,
    val audioMs: Long,
    /** What the outputs are scored against, or null when there is none and only outputs are compared. */
    val reference: Reference?,
    val runs: List<EngineRun>,
    val device: String,
    /** The audio's language: English is scored in words (WER), Japanese in characters (CER). */
    val language: String = Languages.ENGLISH,
    /** Lines for the header, e.g. the reference file's "# convention: …" (#60). */
    val notes: List<String> = emptyList(),
) {
    private val units = TextUnits.forLanguage(language)
    private val byCharacter = units == TextUnits.CHARACTERS
    private val rateName = if (byCharacter) "CER" else "WER"
    private val unitName = if (byCharacter) "characters" else "words"

    /** A reference text. */
    sealed interface Reference {
        /** Exactly the speech in the audio, like the test podcast's ground truth. */
        data class Exact(val source: String, val text: String) : Reference

        /**
         * A whole publisher transcript, of which the audio covers some part: the part is found by
         * text ([ReferenceAlignment]), since inserted ads shift where the audio starts in it.
         * [saved] when it's the copy on the device, as the feed no longer links one.
         */
        data class Transcript(val words: List<TimedWord>, val saved: Boolean = false) : Reference

        /** A publisher transcript without times (HTML or plain text), aligned by text the same way. */
        data class Untimed(val words: List<String>) : Reference

        /**
         * Separate clips with their own texts, each run as one phrase in order (FLEURS, #60):
         * every engine's phrase i is scored against clip i.
         */
        data class Clips(val source: String, val clips: List<Clip>) : Reference

        data class Clip(val id: String, val text: String)
    }

    /** Where the audio is in a [Reference.Transcript], shared by every engine; null when it couldn't be found. */
    val span: ReferenceSpan? by lazy {
        val outputs = runs.map { ReferenceAlignment.words(it.phrases, units) }
        when (val ref = reference) {
            is Reference.Transcript -> ReferenceAlignment.span(ref.words, outputs, units = units)
            is Reference.Untimed -> ReferenceAlignment.span(untimedWords, outputs, timed = false, units = units)
            else -> null
        }
    }

    private val untimedWords: List<TimedWord> by lazy {
        (reference as? Reference.Untimed)?.words.orEmpty().flatMap { units.of(it) }.map { TimedWord(it, 0) }
    }

    /** The text every engine is scored against. */
    val referenceText: String? by lazy {
        when (val ref = reference) {
            is Reference.Exact -> ref.text
            is Reference.Transcript -> span?.let { ReferenceAlignment.text(ref.words, it) }
            is Reference.Untimed -> span?.let { ReferenceAlignment.text(untimedWords, it) }
            is Reference.Clips -> ref.clips.joinToString(" ") { it.text }
            null -> null
        }
    }

    /**
     * One phrase: its audio length, how long the engine took, what it heard, and whether it gave
     * token timestamps (null when the engine can't say, like ML Kit).
     */
    data class PhraseTiming(
        val audioMs: Long,
        val processingMs: Long,
        val text: String = "",
        val hasTimestamps: Boolean? = null,
        /** Where the phrase starts in the audio. */
        val startMs: Long = 0,
    ) {
        val realTimeFactor: Double get() = if (audioMs <= 0) 0.0 else processingMs.toDouble() / audioMs

        val isEmpty: Boolean get() = text.isBlank()

        /**
         * Looks like a hallucination: more words than anyone says in that time (over 6 a second), or
         * the same word or short run of words repeated over and over, a known failure of
         * encoder-decoder models on short or unclear audio.
         */
        val isSuspicious: Boolean
            get() {
                val words = WordErrorRate.normalize(text)
                if (words.isEmpty()) return false
                if (audioMs > 0 && words.size * 1_000.0 / audioMs > MAX_WORDS_PER_SECOND) return true
                return (1..3).any { n -> repeats(words, n) >= MAX_REPEATS }
            }

        private fun repeats(words: List<String>, n: Int): Int {
            var best = 1
            for (start in 0..words.size - n) {
                var count = 1
                var next = start + n
                while (next + n <= words.size && words.subList(next, next + n) == words.subList(start, start + n)) {
                    count++
                    next += n
                }
                best = maxOf(best, count)
            }
            return best
        }
    }

    /** One engine's run over the audio. */
    data class EngineRun(
        val engine: String,
        /** Download size and licence, from the model catalogue; null for ML Kit. */
        val model: String?,
        val loadMs: Long?,
        val phrases: List<PhraseTiming>,
        val text: String,
        /** Peak resident memory of the app while this engine ran, when it could be read. */
        val peakMemoryBytes: Long?,
        val error: String? = null,
    ) {
        val processingMs: Long get() = phrases.sumOf { it.processingMs }
        val phraseAudioMs: Long get() = phrases.sumOf { it.audioMs }
        val realTimeFactor: Double? get() = if (phraseAudioMs <= 0) null else processingMs.toDouble() / phraseAudioMs

        /** The [p]th percentile (0-100, nearest rank) of the per-phrase real-time factors. */
        val emptyPhrases: Int get() = phrases.count { it.isEmpty }

        val suspiciousPhrases: Int get() = phrases.count { it.isSuspicious }

        /** "yes", "no", "partly", or null when the engine doesn't report it. */
        val timestamps: String?
            get() {
                val known = phrases.mapNotNull { it.hasTimestamps }.ifEmpty { return null }
                return when (known.count { it }) {
                    0 -> "no"
                    known.size -> "yes"
                    else -> "partly"
                }
            }

        fun phraseRtfPercentile(p: Int): Double? {
            if (phrases.isEmpty()) return null
            val sorted = phrases.map { it.realTimeFactor }.sorted()
            val rank = ceil(p / 100.0 * sorted.size).toInt() - 1
            return sorted[rank.coerceIn(0, sorted.lastIndex)]
        }
    }

    /** [run]'s error rate: WER, or CER for Japanese; for clips, summed over the clips. */
    fun werOf(run: EngineRun): WordErrorRate? {
        val clips = (reference as? Reference.Clips)?.clips
        if (clips != null) return clipRates(run)?.fold(WordErrorRate.ZERO) { a, b -> a + b }
        return referenceText?.let { WordErrorRate.of(it, run.text, units) }
    }

    /** Each clip's error rate for [run] (null when it isn't a clips reference). */
    fun clipRates(run: EngineRun): List<WordErrorRate>? =
        (reference as? Reference.Clips)?.clips?.mapIndexed { i, clip ->
            WordErrorRate.of(clip.text, run.phrases.getOrNull(i)?.text.orEmpty(), units)
        }

    /** Units of [run]'s output the reference has nothing for (runs of [MIN_UNMATCHED_RUN] insertions). */
    fun unmatchedOf(run: EngineRun): Int? = referenceText?.takeIf { reference !is Reference.Clips }
        ?.let {
            WordErrorRate.unmatchedWords(
                it,
                run.text,
                MIN_UNMATCHED_RUN * if (byCharacter) CHARS_PER_WORD else 1,
                units,
            )
        }

    fun format(): String = buildString {
        appendLine(
            "ASR benchmark: $audio (${formatDuration(audioMs)})" +
                if (language != Languages.ENGLISH) ", $language" else "",
        )
        appendLine(device)
        appendLine("Reference: " + describeReference())
        for (note in notes) appendLine(note)
        if (byCharacter) {
            appendLine(
                "CER (character error rate) after NFKC (full-/half-width forms equal), dropping punctuation and " +
                    "spaces. Not unified, so they count as errors: kanji numerals vs digits (三/3), and loanwords " +
                    "written in katakana vs Latin letters. S/D/I: substitutions, deletions (missed), insertions.",
            )
        } else {
            appendLine(
                "WER after lower-casing, dropping punctuation and spelling out numbers; years still count " +
                    "(\"1990\" vs \"nineteen ninety\"). S/D/I: substitutions, deletions (missed words), insertions.",
            )
        }
        val unmatched = runs.map { unmatchedOf(it) }
        val showWithout = unmatched.any { it != null && it > 0 }
        if (showWithout) {
            appendLine(
                "$rateName without unmatched: leaves out output in long runs the reference has nothing for. That is " +
                    "likely ads or an intro, but can also be text the engine made up, so compare both rates. " +
                    "It's an estimate: some of that output matches reference words by chance, so small " +
                    "differences between engines mean little.",
            )
        }
        appendLine()
        appendLine(
            "engine | load | RTF | phrase RTF p50/p90 | peak RSS | $rateName (S/D/I)" +
                if (showWithout) " | $rateName without unmatched" else "",
        )
        for ((i, run) in runs.withIndex()) {
            val wer = werOf(run)
            appendLine(
                listOfNotNull(
                    run.engine,
                    run.loadMs?.let { "$it ms" } ?: "-",
                    run.realTimeFactor?.let { fmt(it) } ?: "-",
                    "${run.phraseRtfPercentile(50)?.let {
                        fmt(it)
                    } ?: "-"}/${run.phraseRtfPercentile(90)?.let { fmt(it) } ?: "-"}",
                    run.peakMemoryBytes?.let { "${it / (1024 * 1024)} MB" } ?: "-",
                    wer?.rate?.let { "${fmt(it * 100, 1)}% (${wer.substitutions}/${wer.deletions}/${wer.insertions})" }
                        ?: "-",
                    if (showWithout) {
                        unmatched[i]?.let { wer?.rateWithout(it) }?.let { "${fmt(it * 100, 1)}%" } ?: "-"
                    } else {
                        null
                    },
                ).joinToString(" | "),
            )
        }
        (reference as? Reference.Clips)?.let { ref ->
            appendLine()
            appendLine("clip | " + runs.joinToString(" | ") { "${it.engine} $rateName" })
            val rates = runs.map { clipRates(it).orEmpty() }
            for ((i, clip) in ref.clips.withIndex()) {
                appendLine(
                    clip.id + " | " +
                        rates.joinToString(" | ") { r -> r.getOrNull(i)?.rate?.let { fmt(it * 100, 1) + "%" } ?: "-" },
                )
            }
        }
        for ((i, run) in runs.withIndex()) {
            appendLine()
            appendLine("== ${run.engine}" + (run.model?.let { " ($it)" } ?: ""))
            run.error?.let { appendLine("Failed: $it") }
            appendLine(
                "${run.phrases.size} phrases, ${formatDuration(run.phraseAudioMs)} audio in ${run.processingMs} ms; " +
                    "${run.emptyPhrases} empty, ${run.suspiciousPhrases} suspicious (too many or repeated words); " +
                    "timestamps: ${run.timestamps ?: "not reported"}",
            )
            for (phrase in run.phrases.filter { it.isSuspicious }.take(MAX_EXAMPLES)) {
                appendLine("  suspicious (${phrase.audioMs} ms): \"${phrase.text}\"")
            }
            unmatched[i]?.let { appendLine("Unmatched output (likely ads/intro): $it $unitName") }
            appendLine(run.text.ifBlank { "(no text)" })
        }
    }

    private fun describeReference(): String {
        val count = referenceText?.let { units.of(it).size }
        val words = "$count $unitName"
        return when (val ref = reference) {
            null -> "none (outputs only)"

            is Reference.Exact -> "${ref.source}, $words"

            is Reference.Clips -> "${ref.source}, ${ref.clips.size} clips, $words"

            is Reference.Transcript -> (if (ref.saved) "saved " else "") + (
                span?.let { s ->
                    "publisher transcript, aligned by text (span ${formatDuration(
                        s.startMs,
                    )}–${formatDuration(s.endMs)}, " +
                        "offset ${s.offsetMs?.let { formatOffset(it) } ?: "?"}), $words"
                } ?: "publisher transcript, but no part of it matched the outputs (outputs only)"
                )

            is Reference.Untimed -> span?.let { s ->
                "publisher transcript (untimed), aligned by text (words ${s.first + 1}–${s.last + 1}, matched audio " +
                    "${formatDuration(s.audioStartMs)}–${formatDuration(s.audioEndMs)}), $words"
            } ?: "publisher transcript (untimed), but no part of it matched the outputs (outputs only)"
        }
    }

    private fun formatOffset(ms: Long): String = (if (ms >= 0) "+" else "-") + "${abs(ms) / 1000} s"

    private companion object {
        /** About how many characters a word is in Japanese, to count unmatched runs comparably. */
        const val CHARS_PER_WORD = 3

        /** Fewer inserted words in a row than this are misrecognitions, not speech the reference lacks. */
        const val MIN_UNMATCHED_RUN = 8
        const val MAX_WORDS_PER_SECOND = 6.0
        const val MAX_REPEATS = 4
        const val MAX_EXAMPLES = 5
    }

    private fun fmt(value: Double, decimals: Int = 2) = String.format(Locale.US, "%.${decimals}f", value)

    private fun formatDuration(ms: Long): String = String.format(Locale.US, "%d:%02d", ms / 60_000, ms / 1000 % 60)
}
