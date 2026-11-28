package io.github.igarashitm.shadowcast.data

import org.json.JSONObject

/**
 * Saved transcript translations, one JSON object per line: {"i":12,"t":"…"} with the segment
 * index and its translation. Appending a line per segment keeps saving cheap; a half-written last
 * line is skipped, and a later line for the same segment wins.
 */
object TranslationCodec {
    fun encode(segmentIndex: Int, text: String): String = JSONObject().put("i", segmentIndex).put("t", text).toString()

    fun decode(lines: Sequence<String>): Map<Int, String> {
        val out = LinkedHashMap<Int, String>()
        for (line in lines) {
            if (line.isBlank()) continue
            val obj = runCatching { JSONObject(line) }.getOrNull() ?: break
            out[obj.getInt("i")] = obj.getString("t")
        }
        return out
    }
}
