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
 * These labels are provisional, shown while the episode is transcribed: comparing each phrase with
 * running centroids depends on the order, and one early wrong merge makes a centroid the average
 * of two voices that every later phrase of either is close to. Once the episode is done,
 * [SpeakerClustering] groups all phrases again and [SpeakerFinal] relabels what changed (#41).
 */
class SpeakerTracker(private val threshold: Float = DEFAULT_THRESHOLD, private val minPhraseMs: Long = 1_000) {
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

    /** The unit centroid of [speaker] (from 1) and how many phrases shaped it, or null for an unknown speaker. */
    fun centroid(speaker: Int): Pair<FloatArray, Int>? =
        speakers.getOrNull(speaker - 1)?.takeIf { it.count > 0 }?.let { it.centroid to it.count }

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
        /**
         * Phrase-to-centroid cosine similarity above which a phrase joins a speaker. 0.45 (#36)
         * merged the two hosts of every episode tried on the TB336FU; WeSpeaker gives 0.82–0.90
         * between phrases of one voice on the test podcast, so 0.6 keeps one voice together while
         * holding apart voices that a shared microphone makes about 0.5 alike. The final pass
         * ([ClusterSettings.DEFAULT_THRESHOLD]) has the last word.
         */
        const val DEFAULT_THRESHOLD = 0.6f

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
