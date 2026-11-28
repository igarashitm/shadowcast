package io.github.igarashitm.shadowcast.benchmark

import java.util.Locale
import kotlin.math.ceil

/**
 * The results of running speech recognition engines over the same audio (the Debug screen's
 * "ASR benchmark", #40), formatted to paste into an issue.
 */
data class AsrBenchmarkReport(
    /** What was transcribed, e.g. "test podcast" or the episode title with the minutes used. */
    val audio: String,
    val audioMs: Long,
    /** Where the reference text came from, or null when there is none and only outputs are compared. */
    val referenceSource: String?,
    val reference: String?,
    val runs: List<EngineRun>,
    val device: String,
) {
    /**
     * One phrase: its audio length, how long the engine took, what it heard, and whether it gave
     * token timestamps (null when the engine can't say, like ML Kit).
     */
    data class PhraseTiming(
        val audioMs: Long,
        val processingMs: Long,
        val text: String = "",
        val hasTimestamps: Boolean? = null,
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

    fun werOf(run: EngineRun): WordErrorRate? = reference?.let { WordErrorRate.of(it, run.text) }

    fun format(): String = buildString {
        appendLine("ASR benchmark: $audio (${formatDuration(audioMs)})")
        appendLine(device)
        appendLine(
            "Reference: " + (
                referenceSource?.let { "$it, ${WordErrorRate.normalize(reference.orEmpty()).size} words" }
                    ?: "none (outputs only)"
                ),
        )
        appendLine(
            "WER after lower-casing, dropping punctuation and spelling out numbers; years still count " +
                "(\"1990\" vs \"nineteen ninety\"). S/D/I: substitutions, deletions (missed words), insertions.",
        )
        appendLine()
        appendLine("engine | load | RTF | phrase RTF p50/p90 | peak RSS | WER (S/D/I)")
        for (run in runs) {
            val wer = werOf(run)
            appendLine(
                listOf(
                    run.engine,
                    run.loadMs?.let { "$it ms" } ?: "-",
                    run.realTimeFactor?.let { fmt(it) } ?: "-",
                    "${run.phraseRtfPercentile(50)?.let {
                        fmt(it)
                    } ?: "-"}/${run.phraseRtfPercentile(90)?.let { fmt(it) } ?: "-"}",
                    run.peakMemoryBytes?.let { "${it / (1024 * 1024)} MB" } ?: "-",
                    wer?.rate?.let { "${fmt(it * 100, 1)}% (${wer.substitutions}/${wer.deletions}/${wer.insertions})" }
                        ?: "-",
                ).joinToString(" | "),
            )
        }
        for (run in runs) {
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
            appendLine(run.text.ifBlank { "(no text)" })
        }
    }

    private companion object {
        const val MAX_WORDS_PER_SECOND = 6.0
        const val MAX_REPEATS = 4
        const val MAX_EXAMPLES = 5
    }

    private fun fmt(value: Double, decimals: Int = 2) = String.format(Locale.US, "%.${decimals}f", value)

    private fun formatDuration(ms: Long): String = String.format(Locale.US, "%d:%02d", ms / 60_000, ms / 1000 % 60)
}
