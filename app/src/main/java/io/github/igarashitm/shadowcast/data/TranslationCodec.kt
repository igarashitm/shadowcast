package io.github.igarashitm.shadowcast.data

import org.json.JSONObject

/**
 * Saved transcript translations, one JSON object per line: {"i":12,"t":"…","v":2} with the segment
 * index, its translation and how it was made. Appending a line per segment keeps saving cheap; a
 * half-written last line is skipped, and a later line for the same segment wins.
 *
 * Only lines of the current [VERSION] are read, so a change in what's sent to the translator
 * redoes old translations as they're viewed. Version 2 cleans spoken fillers first (#86); lines
 * without a version are version 1.
 */
object TranslationCodec {
    const val VERSION = 2

    fun encode(segmentIndex: Int, text: String, version: Int = VERSION): String =
        JSONObject().put("i", segmentIndex).put("t", text).put("v", version).toString()

    fun decode(lines: Sequence<String>, version: Int = VERSION): Map<Int, String> {
        val out = LinkedHashMap<Int, String>()
        for (line in lines) {
            if (line.isBlank()) continue
            val obj = runCatching { JSONObject(line) }.getOrNull() ?: break
            if (obj.optInt("v", 1) != version) continue
            out[obj.getInt("i")] = obj.getString("t")
        }
        return out
    }
}
