package io.github.igarashitm.shadowcast.feed

import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map

/**
 * When the Add podcast dialog searches while the user types: [DEBOUNCE_MS] after the last
 * keystroke, for at least two characters, or one when the text has CJK characters (a single kanji
 * or kana is already a word), and never for a feed address, which Enter subscribes to instead.
 * Apple's directory allows about 20 searches a minute, so the wait keeps a typed word to one.
 */
object SearchAsYouType {
    const val DEBOUNCE_MS = 500L

    /** The query to search for [text], or null when it is too short, blank or an address. */
    fun queryFor(text: String): String? {
        val query = text.trim()
        if (query.isEmpty() || PodcastSearch.isAddress(query)) return null
        val minimum = if (query.any(::isCjk)) 1 else 2
        return query.takeIf { it.codePointCount(0, it.length) >= minimum }
    }

    /**
     * The searches to run for the text as it is typed. Text that searches nothing (cleared, or an
     * address) breaks a run, so typing the same word again after clearing it searches again.
     */
    @OptIn(FlowPreview::class)
    fun queries(text: Flow<String>): Flow<String> =
        text.debounce(DEBOUNCE_MS).map(::queryFor).distinctUntilChanged().filterNotNull()

    private fun isCjk(c: Char): Boolean = when (Character.UnicodeScript.of(c.code)) {
        Character.UnicodeScript.HAN,
        Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL,
        -> true

        else -> false
    }
}
