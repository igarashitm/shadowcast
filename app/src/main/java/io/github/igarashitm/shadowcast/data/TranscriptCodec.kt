package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import org.json.JSONArray
import org.json.JSONObject

/**
 * One JSON object per line per segment, so saving a new phrase is a cheap append
 * and a half-written last line (app killed mid-write) can simply be skipped.
 *
 * Line format: {"i":3,"s":12040,"e":15600,"w":[["wrap",12040],["your",12300],...]}, plus "sp" with
 * the speaker's name when known. Word indices are not stored; they are reassigned in order on load.
 */
object TranscriptCodec {
    fun encode(segment: TranscriptSegment): String {
        val words = JSONArray()
        segment.words.forEach { words.put(JSONArray().put(it.text).put(it.startMs)) }
        return JSONObject()
            .put("i", segment.index)
            .put("s", segment.startMs)
            .put("e", segment.endMs)
            .put("w", words)
            .apply { segment.speaker?.let { put("sp", it) } }
            .toString()
    }

    /** Decodes lines in order, renumbering words; stops at the first unreadable line. */
    fun decode(lines: Sequence<String>): List<TranscriptSegment> {
        val segments = ArrayList<TranscriptSegment>()
        var wordIndex = 0
        for (line in lines) {
            if (line.isBlank()) continue
            val obj = runCatching { JSONObject(line) }.getOrNull() ?: break
            val segmentIndex = segments.size
            val w = obj.getJSONArray("w")
            val words = (0 until w.length()).map { i ->
                val pair = w.getJSONArray(i)
                TranscriptWord(wordIndex++, pair.getString(0), pair.getLong(1), segmentIndex)
            }
            val speaker = obj.optString("sp").ifEmpty { null }
            segments += TranscriptSegment(segmentIndex, obj.getLong("s"), obj.getLong("e"), words, speaker)
        }
        return segments
    }
}
