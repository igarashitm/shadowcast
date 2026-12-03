package io.github.igarashitm.shadowcast.speaker

import org.json.JSONObject

/**
 * Asks the on-device model who the speakers are (#77), where [IntroNames]' rules leave a speaker
 * unnamed: one prompt with the episode's opening phrases, their labels, the names already known
 * and the candidates; the model answers JSON, label → name and how sure it is. A name is taken
 * when it matches a candidate, or when the model is sure from an explicit introduction.
 */
object IntroPrompt {
    /** The model's name for a label: [candidate] when it matched one, [sure] when it said so. */
    data class Answer(val name: String, val candidate: IntroNames.Candidate?, val sure: Boolean)

    /** At most this much of the opening goes into the prompt, to stay well inside small models' context. */
    const val MAX_CHARS = 6_000

    fun prompt(
        phrases: List<IntroNames.Phrase>,
        unnamed: Collection<String>,
        named: Map<String, String>,
        candidates: List<IntroNames.Candidate>,
    ): String = buildString {
        appendLine("Below is the start of a podcast episode's transcript. Each line is one phrase and starts with")
        appendLine("its speaker label. Find the name of each of these speakers: ${unnamed.sorted().joinToString()}.")
        appendLine("Only use a name the transcript states explicitly, as in \"I'm Dave\" (the speaker of that line)")
        appendLine("or \"with me is Jamison\" (the next other speaker). Don't guess from anything else.")
        if (named.isNotEmpty()) {
            appendLine(
                "Already known: " + named.entries.sortedBy {
                    it.key
                }.joinToString { "${it.key} is ${it.value}" } + ".",
            )
        }
        if (candidates.isNotEmpty()) {
            appendLine("People the podcast's feed mentions: ${candidates.joinToString { it.name }}.")
        }
        appendLine("Answer only with JSON, one entry per speaker asked about, for example:")
        appendLine(
            "{\"Speaker 2\": {\"name\": \"Jamison\", \"sure\": true}, \"Speaker 3\": {\"name\": \"unknown\", \"sure\": false}}",
        )
        appendLine()
        appendLine("Transcript:")
        var used = 0
        for (p in phrases) {
            val line = "${p.label}: ${p.text}"
            if (used + line.length > MAX_CHARS) break
            appendLine(line)
            used += line.length + 1
        }
    }

    /**
     * The usable answers in [answer]: for labels asked about, a name that matches a candidate
     * (shown as [IntroNames.resolve] shows it), or one the model was sure of. Anything
     * unparseable, "unknown" or unsure without a candidate is left out.
     */
    fun parse(
        answer: String,
        unnamed: Collection<String>,
        candidates: List<IntroNames.Candidate>,
    ): Map<String, Answer> {
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) return emptyMap()
        val json = runCatching { JSONObject(answer.substring(start, end + 1)) }.getOrNull() ?: return emptyMap()
        val out = HashMap<String, Answer>()
        for (label in unnamed) {
            val entry = json.optJSONObject(label) ?: continue
            val said = entry.optString("name").trim()
            if (said.isEmpty() || said.equals("unknown", ignoreCase = true) || said.length > MAX_NAME) continue
            val sure = entry.optBoolean("sure", false)
            val matched = IntroNames.resolve(said, candidates)?.takeIf { (_, c) -> IntroNames.matches(said, c.name) }
            when {
                matched != null -> out[label] = Answer(matched.first, matched.second, sure)
                sure -> out[label] = Answer(said, null, true)
            }
        }
        val counts = out.values.groupingBy { it.name }.eachCount()
        return out.filterValues { counts.getValue(it.name) == 1 }
    }

    private const val MAX_NAME = 60
}
