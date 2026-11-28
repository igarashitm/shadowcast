package io.github.igarashitm.shadowcast.speaker

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * The named voices of one podcast (#41): the unit sum of every phrase embedding that was given a
 * name, by the user or a publisher transcript. A new episode's speakers are matched against them,
 * so recurring hosts get their names without renaming each episode.
 *
 * Centroids average away the noise of single phrases, so one voice's centroids from two episodes
 * are far closer than two of its phrases; [MATCH_THRESHOLD] is set above the phrase threshold
 * accordingly, and a match must beat the next voice by [MATCH_MARGIN] so two similar hosts aren't
 * swapped.
 */
class PodcastVoices(val voices: List<Voice> = emptyList()) {
    class Voice(val name: String, val sum: FloatArray, val phrases: Int) {
        val centroid: FloatArray get() = SpeakerClustering.normalized(sum)
    }

    /** These voices with [embeddings] added to [name]'s (a new voice when it isn't known yet). */
    fun learn(name: String, embeddings: List<FloatArray>): PodcastVoices {
        if (embeddings.isEmpty()) return this
        val sum = FloatArray(embeddings.first().size)
        for (e in embeddings) {
            val u = SpeakerClustering.normalized(e)
            for (i in sum.indices) sum[i] += u[i]
        }
        val old = voices.firstOrNull { it.name == name }
        val merged =
            old?.let { v -> Voice(name, FloatArray(sum.size) { v.sum[it] + sum[it] }, v.phrases + embeddings.size) }
                ?: Voice(name, sum, embeddings.size)
        return PodcastVoices(voices.filter { it.name != name } + merged)
    }

    /** These voices without [name], when the user says it was learned wrong. */
    fun forget(name: String) = PodcastVoices(voices.filter { it.name != name })

    /** The voice [centroid] belongs to, unless it's in [rejected], with its similarity; null when none is close enough. */
    fun match(centroid: FloatArray, rejected: Set<String> = emptySet()): Pair<String, Float>? {
        val scored = voices.filter { it.name !in rejected }
            .map { it.name to SpeakerClustering.dot(it.centroid, SpeakerClustering.normalized(centroid)) }
            .sortedByDescending { it.second }
        val best = scored.firstOrNull() ?: return null
        val second = scored.getOrNull(1)?.second ?: -1f
        return best.takeIf { it.second >= MATCH_THRESHOLD && it.second - second >= MATCH_MARGIN }
    }

    /**
     * Label → name for an episode's speakers ([centroids] by label), one label per name, the most
     * similar pairs first; [rejected] names per label are skipped.
     */
    fun names(centroids: Map<Int, FloatArray>, rejected: Map<Int, Set<String>> = emptyMap()): Map<Int, String> {
        val pairs = centroids.mapNotNull { (label, c) ->
            match(c, rejected[label].orEmpty())?.let { Triple(label, it.first, it.second) }
        }
            .sortedByDescending { it.third }
        val out = HashMap<Int, String>()
        for ((label, name, _) in pairs) if (label !in out && name !in out.values) out[label] = name
        return out
    }

    fun encode(): String = JSONArray(
        voices.map { JSONObject().put("name", it.name).put("phrases", it.phrases).put("sum", Vectors.encode(it.sum)) },
    ).toString()

    companion object {
        const val MATCH_THRESHOLD = 0.75f
        const val MATCH_MARGIN = 0.05f

        fun decode(json: String?): PodcastVoices {
            if (json.isNullOrBlank()) return PodcastVoices()
            return runCatching {
                val array = JSONArray(json)
                PodcastVoices(
                    (0 until array.length()).map { i ->
                        val o = array.getJSONObject(i)
                        Voice(o.getString("name"), Vectors.decode(o.getString("sum")), o.getInt("phrases"))
                    },
                )
            }.getOrDefault(PodcastVoices())
        }
    }
}

/** Float vectors as Base64 of little-endian float32, compact enough for a file per episode. */
object Vectors {
    fun encode(v: FloatArray): String {
        val buffer = ByteBuffer.allocate(v.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        for (x in v) buffer.putFloat(x)
        return Base64.getEncoder().encodeToString(buffer.array())
    }

    fun decode(text: String): FloatArray {
        val buffer = ByteBuffer.wrap(Base64.getDecoder().decode(text)).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(buffer.remaining() / Float.SIZE_BYTES) { buffer.getFloat() }
    }
}
