package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.WordTimingEstimator
import kotlin.math.abs

/**
 * Compares a transcript of the test podcast with its [GroundTruth].
 *
 * For each sentence, the *onset error* is the start time given to the first transcribed word that
 * falls after the previous sentence ended, minus the sentence's true start. Positive means the
 * highlight arrives late, negative early (e.g. it ran ahead during a music intro).
 */
object TimingReport {
    data class SentenceResult(
        val sentence: GroundTruth.Sentence,
        /** Null when no transcribed word fell within the sentence. */
        val onsetErrorMs: Long?,
        val wordsTranscribed: Int,
        val wordsExpected: Int,
        /** The transcript's speaker label for most of the sentence's words, if any. */
        val speaker: String? = null,
    )

    data class Result(
        val sentences: List<SentenceResult>,
        /** Words timed inside music-only sections, where nobody speaks. */
        val wordsInMusic: Int,
    ) {
        private val errors get() = sentences.mapNotNull { it.onsetErrorMs }
        val missed: Int get() = sentences.count { it.onsetErrorMs == null }
        val medianAbsErrorMs: Long?
            get() = errors.map(::abs).sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
        val maxAbsErrorMs: Long? get() = errors.maxOfOrNull(::abs)

        /**
         * Share of sentences whose speaker label matches the true speaker, after mapping each label to
         * the true speaker it is most often given to. Null when the transcript has no speakers.
         */
        val speakerAccuracy: Double? get() {
            val labelled = sentences.filter { it.speaker != null }
            if (labelled.isEmpty()) return null
            val mapping = labelled.groupBy { it.speaker }.mapValues { (_, group) ->
                group.groupingBy { it.sentence.speaker }.eachCount().maxBy { it.value }.key
            }
            return labelled.count { mapping[it.speaker] == it.sentence.speaker }.toDouble() / sentences.size
        }

        val wordCoverage: Double get() {
            val expected = sentences.sumOf { it.wordsExpected }
            val matched = sentences.sumOf { minOf(it.wordsTranscribed, it.wordsExpected) }
            return if (expected == 0) 0.0 else matched.toDouble() / expected
        }

        fun format(): String = buildString {
            appendLine("Timing report: ${sentences.size} sentences")
            sentences.forEach { r ->
                val onset = r.onsetErrorMs?.let { "%+6d ms".format(it) } ?: "  missed"
                appendLine(
                    "#%-2d %s at %6d ms  onset %s  words %d/%d  \"%s\"".format(
                        r.sentence.index,
                        r.sentence.speaker.padEnd(5),
                        r.sentence.startMs,
                        onset,
                        r.wordsTranscribed,
                        r.wordsExpected,
                        r.sentence.text.take(40),
                    ),
                )
            }
            append("Median |onset error| ${medianAbsErrorMs ?: "-"} ms, max ${maxAbsErrorMs ?: "-"} ms, ")
            append("missed $missed, words in music-only sections $wordsInMusic, ")
            append("word coverage %.0f%%".format(wordCoverage * 100))
            speakerAccuracy?.let { append(", speakers right %.0f%%".format(it * 100)) }
        }
    }

    fun compute(truth: GroundTruth, segments: List<TranscriptSegment>): Result {
        val speakerOf = segments.flatMap { s -> s.words.map { it.index to s.speaker } }.toMap()
        val words = segments.flatMap { it.words }.sortedBy { it.startMs }
        val sentences = truth.sentences.sortedBy { it.startMs }
        val results = sentences.mapIndexed { i, sentence ->
            val windowStart = if (i == 0) Long.MIN_VALUE else sentences[i - 1].endMs
            val inSentence = words.filter { it.startMs >= windowStart && it.startMs < sentence.endMs }
            SentenceResult(
                sentence = sentence,
                onsetErrorMs = inSentence.firstOrNull()?.let { it.startMs - sentence.startMs },
                wordsTranscribed = inSentence.size,
                wordsExpected = WordTimingEstimator.tokenize(sentence.text).size,
                speaker = inSentence.mapNotNull { speakerOf[it.index] }.groupingBy { it }.eachCount()
                    .maxByOrNull { it.value }?.key,
            )
        }
        // Music overlapping speech (a bed) is expected to contain words; only count music-only sections.
        val musicOnly = truth.music.filter { m -> sentences.none { it.startMs < m.endMs && it.endMs > m.startMs } }
        val wordsInMusic = words.count { w -> musicOnly.any { w.startMs >= it.startMs && w.startMs < it.endMs } }
        return Result(results, wordsInMusic)
    }
}
