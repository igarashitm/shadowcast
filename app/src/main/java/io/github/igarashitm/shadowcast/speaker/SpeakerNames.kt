package io.github.igarashitm.shadowcast.speaker

import io.github.igarashitm.shadowcast.transcript.TranscriptSegment

/**
 * Puts names and stable numbers on speaker clusters (#41).
 *
 * [stableLabels] keeps the labels the player already shows: the final clustering is mapped onto
 * the online labels by the time they share, so a phrase only changes when its speaker really
 * changes. [fromPublisher] names clusters from a publisher transcript that says who speaks when.
 */
object SpeakerNames {
    /**
     * Label numbers (from 1) for [clusters], reusing [current] labels: each cluster takes the
     * current label it shares most voiced time with, larger clusters first, and the rest get the
     * next free numbers.
     */
    fun stableLabels(phrases: List<PhraseVoice>, clusters: IntArray, current: List<Int?>): IntArray {
        val shared = HashMap<Int, HashMap<Int, Long>>()
        val voiced = HashMap<Int, Long>()
        for (i in phrases.indices) {
            val c = clusters[i].takeIf { it >= 0 } ?: continue
            voiced.merge(c, phrases[i].durationMs, Long::plus)
            current[i]?.let { shared.getOrPut(c) { HashMap() }.merge(it, phrases[i].durationMs, Long::plus) }
        }
        val label = HashMap<Int, Int>()
        val taken = HashSet<Int>()
        for (c in voiced.keys.sortedByDescending { voiced[it] }) {
            val pick = shared[c]?.entries?.filter { it.key !in taken }?.maxByOrNull { it.value }?.key ?: continue
            label[c] = pick
            taken += pick
        }
        var next = (taken.maxOrNull() ?: 0) + 1
        for (c in voiced.keys.sorted()) if (c !in label) label[c] = next++.also { taken += it }
        return IntArray(phrases.size) { i -> clusters[i].takeIf { it >= 0 }?.let { label.getValue(it) } ?: 0 }
    }

    /** Below this share of a label's voiced time, a publisher speaker doesn't name it. */
    const val MIN_PUBLISHER_SHARE = 0.6

    /**
     * Label → name from the publisher's speakers ([publisher] in audio time): a name goes to the
     * label whose voiced time it covers most, when it covers at least [MIN_PUBLISHER_SHARE] of
     * it, one name per label and one label per name.
     */
    fun fromPublisher(
        phrases: List<PhraseVoice>,
        labels: IntArray,
        publisher: List<TranscriptSegment>,
    ): Map<Int, String> {
        val truth = SpeakerScore.truthFor(phrases, publisher)
        val byLabel = HashMap<Int, HashMap<String, Long>>()
        val voiced = HashMap<Int, Long>()
        for (i in phrases.indices) {
            if (labels[i] <= 0) continue
            voiced.merge(labels[i], phrases[i].durationMs, Long::plus)
            truth[i]?.let { byLabel.getOrPut(labels[i]) { HashMap() }.merge(it, phrases[i].durationMs, Long::plus) }
        }
        val candidates = byLabel.flatMap { (label, names) ->
            names.map { (name, ms) -> Triple(label, name, ms.toDouble() / requireNotNull(voiced[label])) }
        }.filter { it.third >= MIN_PUBLISHER_SHARE }.sortedByDescending { it.third }
        val out = HashMap<Int, String>()
        for ((label, name, _) in candidates) if (label !in out && name !in out.values) out[label] = name
        return out
    }
}
