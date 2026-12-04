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
 *
 * Text that is only becoming an address ([looksLikeAddress]) isn't searched either (#81): a
 * private feed's address carries a personal token, and its first characters must not reach the
 * directories or the debug log before the whole address is typed.
 */
object SearchAsYouType {
    const val DEBOUNCE_MS = 500L

    /** The query to search for [text], or null when it is too short, blank or an address. */
    fun queryFor(text: String): String? {
        val query = text.trim()
        if (query.isEmpty() || looksLikeAddress(query)) return null
        val minimum = if (query.any(::isCjk)) 1 else 2
        return query.takeIf { it.codePointCount(0, it.length) >= minimum }
    }

    /**
     * True when [text] is a feed address or plausibly on its way to one: it has `://`, starts with
     * `http`, `www.` or `feed:`, or is a single word with a `/` or a dot followed by a letter
     * (`example.com/feed`). Search words with spaces ("Mr. Robot") still search, and so does a
     * single word ending in a dot ("Mr.").
     */
    fun looksLikeAddress(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        val lower = t.lowercase()
        if ("://" in t || ADDRESS_STARTS.any(lower::startsWith)) return true
        return t.none(Char::isWhitespace) && ('/' in t || DOT_LETTER.containsMatchIn(t))
    }

    private val ADDRESS_STARTS = listOf("http", "www.", "feed:")
    private val DOT_LETTER = Regex("""\.\p{L}""")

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
