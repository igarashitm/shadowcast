package io.github.igarashitm.shadowcast.feed

/**
 * Completes the last word of a half-typed search for Apple (#71), which only matches whole words:
 * "softw" asks Apple for "software". The word list is sorted once, and a prefix's completions are
 * found by binary search for the start of its range, so each keystroke reads only the words that
 * share the prefix. The shortest completion wins, alphabetically among equals ("progr" →
 * "program"). A last word that is already a word, has no completion, or isn't letters is left
 * alone, and only Latin-script queries are completed: CJK text goes to Apple as typed.
 */
class WordCompletion(words: Collection<String>) {
    private val sorted: Array<String> = words.asSequence()
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() && it.all(Char::isLetter) }
        .distinct()
        .sorted()
        .toList()
        .toTypedArray()

    /** [query] with its last word completed, or null when it should go to Apple as typed. */
    fun complete(query: String): String? {
        val text = query.trim()
        if (text.isEmpty() || !text.all { !it.isLetter() || Character.UnicodeScript.of(it.code) == LATIN }) return null
        val start = text.lastIndexOf(' ') + 1
        val last = text.substring(start)
        if (last.length < MIN_PREFIX || !last.all(Char::isLetter)) return null
        val completion = completionOf(last.lowercase()) ?: return null
        return text.substring(0, start) + completion
    }

    private fun completionOf(prefix: String): String? {
        var low = 0
        var high = sorted.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (sorted[mid] < prefix) low = mid + 1 else high = mid
        }
        if (low < sorted.size && sorted[low] == prefix) return null
        var best: String? = null
        var i = low
        while (i < sorted.size && sorted[i].startsWith(prefix)) {
            if (best == null || sorted[i].length < best.length) best = sorted[i]
            i++
        }
        return best
    }

    private companion object {
        val LATIN: Character.UnicodeScript = Character.UnicodeScript.LATIN
        const val MIN_PREFIX = 2
    }
}
