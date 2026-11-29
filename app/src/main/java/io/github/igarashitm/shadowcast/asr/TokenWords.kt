package io.github.igarashitm.shadowcast.asr

/** A recognized word and when it starts and ends in the audio, in milliseconds. */
data class TimedToken(val text: String, val startMs: Long, val endMs: Long)

/**
 * Words with their times from a transducer's tokens (#40): sherpa-onnx gives each subword token
 * its start time in the phrase, and Parakeet TDT also how long it lasts. A token that starts a word
 * is marked with a leading "▁" or space; punctuation and word pieces join the word before them.
 * Parakeet writes a lone "▁" before digits ("▁November", "▁", "9", "th"), so a word start without
 * letters carries over to the next token: otherwise the device produced "November9th".
 * So Parakeet words get measured times, not estimates.
 */
object TokenWords {
    private const val WORD_START = '▁'
    private const val MS_PER_SEC = 1000

    /**
     * The words of [tokens] at [timestampsSec] (and [durationsSec], when given) after
     * [phraseStartMs], or null when the times don't match the tokens and must be estimated.
     */
    fun words(
        tokens: List<String>,
        timestampsSec: FloatArray,
        durationsSec: FloatArray?,
        phraseStartMs: Long,
        phraseEndMs: Long,
    ): List<TimedToken>? {
        if (tokens.isEmpty()) return emptyList()
        if (timestampsSec.size != tokens.size) return null
        val words = mutableListOf<TimedToken>()
        var text = StringBuilder()
        var start = 0L
        var end = 0L
        var pendingStart = false
        for ((i, token) in tokens.withIndex()) {
            val tokenStart = phraseStartMs + (timestampsSec[i] * MS_PER_SEC).toLong()
            val duration = durationsSec?.getOrNull(i)?.takeIf { it > 0 }
            val tokenEnd = duration?.let { tokenStart + (it * MS_PER_SEC).toLong() } ?: tokenStart
            val marked = token.firstOrNull() == WORD_START || token.firstOrNull() == ' '
            val piece = token.trimStart(WORD_START, ' ')
            val hasText = piece.any { it.isLetterOrDigit() }
            val startsWord = marked || pendingStart
            pendingStart = marked && piece.isEmpty()
            if (startsWord && text.isNotEmpty() && piece.isNotEmpty() && (hasText || marked)) {
                words += TimedToken(text.toString(), start, end)
                text = StringBuilder()
            }
            if (text.isEmpty()) start = tokenStart
            text.append(piece)
            end = maxOf(end, tokenEnd)
        }
        if (text.isNotEmpty()) words += TimedToken(text.toString(), start, end)
        val clamped = words.filter { it.text.isNotBlank() }.map {
            it.copy(
                startMs = it.startMs.coerceIn(phraseStartMs, phraseEndMs),
                endMs = it.endMs.coerceIn(phraseStartMs, phraseEndMs),
            )
        }
        return joinDomains(clamped)
    }

    /**
     * Domain names the smaller model splits at the dot ("fly. IO", "Depot. Dev") joined again
     * ("fly.io", "Depot.dev"), so they read right and a sentence split never falls inside one.
     * Only endings that aren't common English words are joined, so "it. So" stays two sentences.
     */
    fun joinDomains(words: List<TimedToken>): List<TimedToken> {
        val out = mutableListOf<TimedToken>()
        for (word in words) {
            val previous = out.lastOrNull()
            val ending = word.text.trimEnd { !it.isLetterOrDigit() }
            val trailing = word.text.substring(ending.length)
            if (previous != null && ending.lowercase() in DOMAIN_ENDINGS && isDomainStart(previous.text)) {
                out[out.lastIndex] =
                    previous.copy(text = previous.text + ending.lowercase() + trailing, endMs = word.endMs)
            } else {
                out += word
            }
        }
        return out
    }

    private fun isDomainStart(text: String): Boolean = text.endsWith(".") &&
        text.dropLast(1).let { name -> name.length >= 2 && name.all { it.isLetterOrDigit() || it == '-' } }

    private val DOMAIN_ENDINGS = setOf("io", "dev", "com", "org", "net", "sh", "gg", "fm", "xyz", "ly")
}
