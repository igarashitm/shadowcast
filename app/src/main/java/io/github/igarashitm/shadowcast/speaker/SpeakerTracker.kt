package io.github.igarashitm.shadowcast.speaker

import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tells speakers apart from one voice embedding per phrase (see [SpeakerEmbedder]), while
 * transcription streams. The phrase segmenter cuts at pauses, which usually coincide with turn
 * changes, so one speaker per phrase is a good first approximation.
 *
 * Each phrase joins the speaker whose average embedding is most similar (cosine) if that is at
 * least [threshold], or starts a new speaker. Speakers are numbered in order of first appearance.
 * Phrases shorter than [minPhraseMs] carry too little voice to judge and continue the previous
 * speaker without changing any average.
 *
 * Online clustering can create a spurious speaker from a few odd phrases (a laugh, music under a
 * voice), so [cleanup] merges speakers with less than [minShare] of the voiced time into their
 * nearest neighbour once the episode is done.
 */
class SpeakerTracker(
    private val threshold: Float = DEFAULT_THRESHOLD,
    private val minPhraseMs: Long = 1_000,
    private val minShare: Double = 0.1,
) {
    private class Speaker(val sum: FloatArray, var count: Int, var voicedMs: Long) {
        val centroid: FloatArray get() = normalized(sum)
    }

    private val speakers = ArrayList<Speaker>()
    private var last: Int = -1

    val count: Int get() = speakers.size

    /**
     * The speaker number (from 1) for a phrase of [durationMs] with [embedding], plus the best
     * similarity found, for the debug log. Null speaker when nothing can be said yet.
     */
    fun assign(embedding: FloatArray?, durationMs: Long): Assignment {
        if (embedding == null || durationMs < minPhraseMs) {
            if (last >= 0) speakers[last].voicedMs += durationMs
            return Assignment(last.takeIf { it >= 0 }?.plus(1), null)
        }
        val unit = normalized(embedding)
        val best = speakers.indices.maxByOrNull { cosine(speakers[it].centroid, unit) }
        val similarity = best?.let { cosine(speakers[it].centroid, unit) }
        val index = if (best != null && similarity != null && similarity >= threshold) {
            best
        } else {
            speakers += Speaker(FloatArray(unit.size), 0, 0)
            speakers.lastIndex
        }
        val speaker = speakers[index]
        for (i in unit.indices) speaker.sum[i] += unit[i]
        speaker.count++
        speaker.voicedMs += durationMs
        last = index
        return Assignment(index + 1, similarity)
    }

    data class Assignment(val speaker: Int?, val similarity: Float?)

    /**
     * Speakers to merge or renumber after the episode, as speaker number → new number: rare
     * speakers join their nearest frequent one, and the rest are numbered again in order.
     */
    fun cleanup(): Map<Int, Int> {
        val total = speakers.sumOf { it.voicedMs }.takeIf { it > 0 } ?: return emptyMap()
        val kept = speakers.indices.filter { speakers[it].voicedMs.toDouble() / total >= minShare }
            .ifEmpty { listOf(speakers.indices.maxBy { speakers[it].voicedMs }) }
        val renumber = kept.withIndex().associate { (n, index) -> index to n }
        val mapping = HashMap<Int, Int>()
        for (index in speakers.indices) {
            val target = renumber[index]
                ?: renumber.getValue(kept.maxBy { cosine(speakers[it].centroid, speakers[index].centroid) })
            if (target != index) mapping[index + 1] = target + 1
        }
        return mapping
    }

    /** The tracker's state, saved with the transcript so a resumed transcription keeps its numbers. */
    fun snapshot(): String = JSONObject()
        .put("last", last)
        .put(
            "speakers",
            JSONArray().apply {
                for (s in speakers) {
                    put(
                        JSONObject()
                            .put("count", s.count)
                            .put("voicedMs", s.voicedMs)
                            .put("sum", JSONArray().apply { for (v in s.sum) put(v.toDouble()) }),
                    )
                }
            },
        )
        .toString()

    fun restore(snapshot: String) {
        val json = JSONObject(snapshot)
        speakers.clear()
        val list = json.getJSONArray("speakers")
        for (i in 0 until list.length()) {
            val s = list.getJSONObject(i)
            val sum = s.getJSONArray("sum")
            speakers += Speaker(
                FloatArray(sum.length()) { sum.getDouble(it).toFloat() },
                s.getInt("count"),
                s.getLong("voicedMs"),
            )
        }
        last = json.getInt("last").coerceIn(-1, speakers.lastIndex)
    }

    companion object {
        /** Cosine similarity above which two phrases count as the same voice; tuned on a device. */
        const val DEFAULT_THRESHOLD = 0.45f

        fun label(speaker: Int): String = "Speaker $speaker"

        private fun normalized(v: FloatArray): FloatArray {
            val norm = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
            return if (norm == 0f) v.copyOf() else FloatArray(v.size) { v[it] / norm }
        }

        private fun cosine(a: FloatArray, b: FloatArray): Float {
            var dot = 0f
            for (i in a.indices) dot += a[i] * b[i]
            return dot
        }
    }
}
