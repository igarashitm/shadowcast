package io.github.igarashitm.shadowcast.speaker

import kotlin.math.sqrt

/** One phrase's place in the audio and its voice embedding, or null when none was computed. */
class PhraseVoice(val segmentIndex: Int, val startMs: Long, val endMs: Long, val embedding: FloatArray?) {
    val durationMs: Long get() = endMs - startMs
}

/**
 * How [SpeakerClustering] groups phrases.
 *
 * [threshold] is the average cosine similarity between all phrase pairs of two groups above which
 * they are one speaker (average linkage). It is lower than a phrase-to-centroid similarity for the
 * same voices: a centroid averages away each phrase's noise. [centered] subtracts the episode's mean
 * embedding first, which removes what every voice in the recording shares (room, microphone,
 * mastering). [minPhraseMs] and [minShare] are as in [SpeakerTracker].
 */
data class ClusterSettings(
    val threshold: Float = DEFAULT_THRESHOLD,
    val minPhraseMs: Long = 1_000,
    val minShare: Double = 0.05,
    val centered: Boolean = false,
) {
    override fun toString() = "threshold %.2f, %s, min phrase %d ms, min share %.0f%%"
        .format(threshold, if (centered) "centered" else "raw", minPhraseMs, minShare * 100)

    companion object {
        /**
         * The default average-linkage threshold. On the synthetic test podcast (two piper voices),
         * WeSpeaker ResNet34-LM gave 0.82–0.90 between phrases of one voice and 0.10–0.37 between
         * the two. Real hosts sharing a microphone chain sit closer: on the TB336FU, every phrase of
         * three two-host episodes reached 0.70–0.97 against one online centroid, which a mixed
         * centroid of two voices about 0.5 apart produces. 0.6 sits between those; the Speaker
         * report (Debug) sweeps it on real episodes with publisher speaker names, and this is
         * where its best value goes.
         */
        const val DEFAULT_THRESHOLD = 0.6f
    }
}

/**
 * Groups an episode's phrases by voice once all of them are known (#41). The online
 * [SpeakerTracker] labels phrases as they stream, but it compares each phrase with running
 * centroids: one early wrong merge makes a centroid the average of two voices, and every later
 * phrase of either voice is then close to it, so a whole episode collapses into one speaker. This
 * pass doesn't depend on the order: agglomerative clustering with average linkage merges the two
 * most similar groups until no pair reaches the threshold, then folds groups with less than
 * [ClusterSettings.minShare] of the voiced time into their nearest neighbour.
 *
 * Phrases shorter than [ClusterSettings.minPhraseMs] or without an embedding don't shape the
 * groups; they join the nearest group (by embedding) or the phrase before them. Groups are
 * numbered from 0 in order of first appearance.
 */
object SpeakerClustering {
    fun cluster(phrases: List<PhraseVoice>, settings: ClusterSettings = ClusterSettings()): IntArray {
        val units = units(phrases, settings.centered)
        val usable = phrases.indices.filter { units[it] != null && phrases[it].durationMs >= settings.minPhraseMs }
        val assigned = IntArray(phrases.size) { -1 }
        if (usable.isEmpty()) return assigned
        val groups = agglomerate(usable.map { requireNotNull(units[it]) }, settings.threshold)
        for ((k, group) in groups.withIndex()) for (member in group) assigned[usable[member]] = k
        val folded =
            fold(groups, usable.map { phrases[it].durationMs }, usable.map { requireNotNull(units[it]) }, settings)
        for (i in usable) assigned[i] = folded[assigned[i]]
        val sums = HashMap<Int, FloatArray>()
        for (i in usable) {
            val sum = sums.getOrPut(assigned[i]) { FloatArray(requireNotNull(units[i]).size) }
            add(sum, requireNotNull(units[i]))
        }
        for (i in phrases.indices) {
            if (assigned[i] >= 0) continue
            val unit = units[i]
            assigned[i] = unit?.let { u -> sums.maxByOrNull { (_, sum) -> dot(sum, u) / norm(sum) }?.key } ?: -1
        }
        for (i in phrases.indices) if (assigned[i] < 0 && i > 0) assigned[i] = assigned[i - 1]
        for (i in phrases.indices.reversed()) {
            if (assigned[i] < 0 &&
                i < phrases.lastIndex
            ) {
                assigned[i] = assigned[i + 1]
            }
        }
        return renumber(assigned)
    }

    /** Unit embeddings, centered on their mean first when [centered]; null where a phrase has none. */
    fun units(phrases: List<PhraseVoice>, centered: Boolean): List<FloatArray?> {
        val raw = phrases.map { p -> p.embedding?.let { normalized(it) } }
        if (!centered) return raw
        val present = raw.filterNotNull()
        if (present.size < 2) return raw
        val mean = FloatArray(present.first().size)
        for (u in present) add(mean, u)
        for (d in mean.indices) mean[d] /= present.size
        return raw.map { u -> u?.let { normalized(FloatArray(it.size) { d -> it[d] - mean[d] }) } }
    }

    /**
     * Average-linkage clustering of unit vectors, as lists of member indices. The similarity of
     * two groups is the mean cosine over all their pairs, kept in a matrix updated by the
     * Lance–Williams rule, with each row's best partner cached so a merge costs a row, not the
     * whole matrix.
     */
    private fun agglomerate(units: List<FloatArray>, threshold: Float): List<List<Int>> {
        val n = units.size
        val sim = Array(n) { i ->
            FloatArray(n) { j ->
                if (i ==
                    j
                ) {
                    Float.NEGATIVE_INFINITY
                } else {
                    dot(units[i], units[j])
                }
            }
        }
        val size = IntArray(n) { 1 }
        val active = BooleanArray(n) { true }
        val members = Array(n) { mutableListOf(it) }
        val best = IntArray(n) { i -> bestOf(sim[i], active, i) }
        while (true) {
            var a = -1
            for (i in 0 until n) {
                if (active[i] && best[i] >= 0 && (a < 0 || sim[i][best[i]] > sim[a][best[a]])) a = i
            }
            if (a < 0 || sim[a][best[a]] < threshold) break
            val b = best[a]
            for (k in 0 until n) {
                if (!active[k] || k == a || k == b) continue
                val merged = (size[a] * sim[a][k] + size[b] * sim[b][k]) / (size[a] + size[b])
                sim[a][k] = merged
                sim[k][a] = merged
            }
            size[a] += size[b]
            members[a] += members[b]
            active[b] = false
            for (k in 0 until n) {
                if (!active[k]) continue
                if (k == a || best[k] == a || best[k] == b) {
                    best[k] = bestOf(sim[k], active, k)
                } else if (sim[k][a] > sim[k][best[k]]) {
                    best[k] = a
                }
            }
        }
        return (0 until n).filter { active[it] }.sortedBy { members[it].min() }.map { members[it] }
    }

    private fun bestOf(row: FloatArray, active: BooleanArray, self: Int): Int {
        var best = -1
        for (j in row.indices) if (j != self && active[j] && (best < 0 || row[j] > row[best])) best = j
        return best
    }

    /** Group → group it ends up in: groups under the minimum share join their most similar large group. */
    private fun fold(
        groups: List<List<Int>>,
        durations: List<Long>,
        units: List<FloatArray>,
        settings: ClusterSettings,
    ): IntArray {
        val voiced = groups.map { g -> g.sumOf { durations[it] } }
        val total = voiced.sum().toDouble()
        val large = groups.indices.filter { voiced[it] / total >= settings.minShare }
            .ifEmpty { listOf(voiced.indices.maxBy { voiced[it] }) }
        val sums = groups.map { g -> FloatArray(units.first().size).also { s -> for (m in g) add(s, units[m]) } }
        return IntArray(groups.size) { k ->
            if (k in large) {
                k
            } else {
                large.maxBy { l -> dot(sums[k], sums[l]) / (groups[k].size * groups[l].size) }
            }
        }
    }

    private fun renumber(assigned: IntArray): IntArray {
        val order = HashMap<Int, Int>()
        return IntArray(assigned.size) { i -> if (assigned[i] < 0) -1 else order.getOrPut(assigned[i]) { order.size } }
    }

    /** The unit mean of [units], or null when there are none. */
    fun centroid(units: List<FloatArray>): FloatArray? {
        if (units.isEmpty()) return null
        val sum = FloatArray(units.first().size)
        for (u in units) add(sum, u)
        return normalized(sum)
    }

    fun normalized(v: FloatArray): FloatArray {
        val n = norm(v)
        return if (n == 0f) v.copyOf() else FloatArray(v.size) { v[it] / n }
    }

    fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    private fun norm(v: FloatArray): Float = sqrt(dot(v, v)).takeIf { it > 0f } ?: 1f

    private fun add(sum: FloatArray, v: FloatArray) {
        for (i in sum.indices) sum[i] += v[i]
    }
}
