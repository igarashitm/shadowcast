package io.github.igarashitm.shadowcast.benchmark

import org.json.JSONObject

/** Known timings of the synthetic test podcast (see scripts/test-podcast). */
data class GroundTruth(val durationMs: Long, val sentences: List<Sentence>, val music: List<Music>) {
    data class Sentence(val index: Int, val speaker: String, val text: String, val startMs: Long, val endMs: Long)

    data class Music(val kind: String, val startMs: Long, val endMs: Long)

    companion object {
        const val AUDIO_ASSET = "test-podcast.wav"
        const val TRUTH_ASSET = "ground-truth.json"

        fun parse(json: String): GroundTruth {
            val root = JSONObject(json)
            val sentences = root.getJSONArray("sentences").let { array ->
                (0 until array.length()).map { i ->
                    val o = array.getJSONObject(i)
                    Sentence(
                        index = o.getInt("index"),
                        speaker = o.getString("speaker"),
                        text = o.getString("text"),
                        startMs = o.getLong("startMs"),
                        endMs = o.getLong("endMs"),
                    )
                }
            }
            val music = root.optJSONArray("music")?.let { array ->
                (0 until array.length()).map { i ->
                    val o = array.getJSONObject(i)
                    Music(o.getString("kind"), o.getLong("startMs"), o.getLong("endMs"))
                }
            }.orEmpty()
            return GroundTruth(root.getLong("durationMs"), sentences, music)
        }
    }
}
