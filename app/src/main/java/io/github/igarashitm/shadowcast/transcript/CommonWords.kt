package io.github.igarashitm.shadowcast.transcript

import android.content.Context

/**
 * Common English words, from the bundled `common-words.txt`: SCOWL (Spell Checker Oriented Word
 * Lists, by Kevin Atkinson) sizes 10 to 35, English and American, lower case, without possessives.
 * Its permissive licence asks for its notice to be kept; it ships beside the list as
 * `common-words-LICENSE.txt`. Proper names are in other SCOWL lists, so names stay out of it.
 * Used to tell ordinary words from names ([NameCorrector]).
 */
object CommonWords {
    const val ASSET = "common-words.txt"

    @Volatile private var cached: Set<String>? = null

    /** The list, read once; empty when the asset can't be read, which only makes name correction less careful. */
    fun load(context: Context): Set<String> = cached ?: runCatching {
        context.assets.open(ASSET).bufferedReader().use { parse(it.readText()) }
    }.getOrDefault(emptySet()).also { cached = it }

    fun parse(text: String): Set<String> = text.lineSequence().map {
        it.trim().lowercase()
    }.filter { it.isNotEmpty() }.toHashSet()
}
