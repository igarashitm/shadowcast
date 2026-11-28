package io.github.igarashitm.shadowcast.speaker

import io.github.igarashitm.shadowcast.transcript.TranscriptSegment

/**
 * Scores speaker clusters against known speakers (#41), for the debug Speaker report: the
 * publisher's transcript names who speaks each paragraph, and that, placed on the audio, is the
 * truth our clusters are compared with.
 *
 * Purity is the share of voiced time whose cluster's main speaker is the true one (low when voices
 * merge); coverage is the share whose speaker's main cluster is the one it got (low when a voice is
 * split). [Result.f] balances the two, and the sweep ranks settings by it.
 */
object SpeakerScore {
    data class Result(
        val purity: Double,
        val coverage: Double,
        val found: Int,
        val truth: Int,
        /** Cluster (from 0) → true speaker → voiced milliseconds. */
        val confusion: Map<Int, Map<String, Long>>,
    ) {
        val f: Double get() = if (purity + coverage == 0.0) 0.0 else 2 * purity * coverage / (purity + coverage)
    }

    /** The true speaker of each phrase: the publisher speaker overlapping it most, or null. */
    fun truthFor(phrases: List<PhraseVoice>, publisher: List<TranscriptSegment>): List<String?> {
        val spans = publisher.filter { it.speaker != null }.sortedBy { it.startMs }
        return phrases.map { phrase ->
            val overlap = HashMap<String, Long>()
            for (s in spans) {
                if (s.startMs >= phrase.endMs) break
                val o = minOf(s.endMs, phrase.endMs) - maxOf(s.startMs, phrase.startMs)
                if (o > 0) overlap.merge(requireNotNull(s.speaker), o, Long::plus)
            }
            overlap.maxByOrNull { it.value }?.takeIf { it.value * 2 >= phrase.durationMs }?.key
        }
    }

    fun score(phrases: List<PhraseVoice>, clusters: IntArray, truth: List<String?>): Result {
        val confusion = HashMap<Int, HashMap<String, Long>>()
        for (i in phrases.indices) {
            val who = truth[i] ?: continue
            if (clusters[i] < 0) continue
            confusion.getOrPut(clusters[i]) { HashMap() }.merge(who, phrases[i].durationMs, Long::plus)
        }
        val total = confusion.values.sumOf { it.values.sum() }.toDouble()
        if (total == 0.0) return Result(0.0, 0.0, 0, 0, emptyMap())
        val purity = confusion.values.sumOf { it.values.max() } / total
        val speakers = confusion.values.flatMap { it.keys }.toSet()
        val coverage = speakers.sumOf { who -> confusion.values.maxOf { it[who] ?: 0L } } / total
        return Result(purity, coverage, confusion.size, speakers.size, confusion)
    }

    data class Row(val settings: ClusterSettings, val result: Result)

    /** Every combination of the given settings, best first (F, then the speaker count closest to the truth). */
    fun sweep(
        phrases: List<PhraseVoice>,
        truth: List<String?>,
        thresholds: List<Float> = (6..18).map { it * 0.05f },
        minShares: List<Double> = listOf(0.0, 0.05, 0.1),
        minPhrases: List<Long> = listOf(1_000, 2_000),
        centering: List<Boolean> = listOf(false, true),
    ): List<Row> {
        val rows = mutableListOf<Row>()
        for (centered in centering) {
            for (minPhrase in minPhrases) {
                for (minShare in minShares) {
                    for (t in thresholds) {
                        val settings = ClusterSettings(t, minPhrase, minShare, centered)
                        rows += Row(settings, score(phrases, SpeakerClustering.cluster(phrases, settings), truth))
                    }
                }
            }
        }
        return rows.sortedWith(
            compareByDescending<Row> { it.result.f }.thenBy { kotlin.math.abs(it.result.found - it.result.truth) },
        )
    }

    /**
     * How the online tracker did on the same phrases, to see whether drifting centroids collapse
     * speakers: phrases in order, as during transcription.
     */
    fun online(
        phrases: List<PhraseVoice>,
        truth: List<String?>,
        threshold: Float = SpeakerTracker.DEFAULT_THRESHOLD,
    ): Result {
        val tracker = SpeakerTracker(threshold)
        val clusters = IntArray(phrases.size) { i ->
            (tracker.assign(phrases[i].embedding, phrases[i].durationMs).speaker ?: 0) - 1
        }
        return score(phrases, clusters, truth)
    }

    fun format(result: Result): String = buildString {
        append(
            "purity %.0f%%, coverage %.0f%%, F %.2f, %d clusters for %d speakers"
                .format(result.purity * 100, result.coverage * 100, result.f, result.found, result.truth),
        )
        for ((cluster, row) in result.confusion.toSortedMap()) {
            append("\n  cluster ${cluster + 1}: ")
            append(row.entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value / 1000} s" })
        }
    }
}
