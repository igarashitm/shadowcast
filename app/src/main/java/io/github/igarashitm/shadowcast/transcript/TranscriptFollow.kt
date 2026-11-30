package io.github.igarashitm.shadowcast.transcript

import kotlin.math.abs

/**
 * Where the transcript scrolls to keep the word being spoken readable, in pixels on one vertical
 * axis. The list moves only when the active word's line comes within [MARGIN_LINES] lines of the
 * visible bottom (or goes above the top), and then puts that line a third of the way down, so
 * lines don't shift on every word and long phrases, even taller than the screen, keep following.
 * A word entirely out of view is left alone: the user has scrolled elsewhere to read, and the next
 * phrase brings the transcript back, as before.
 */
object TranscriptFollow {
    const val MARGIN_LINES = 2f

    /**
     * How far to scroll (positive moves the text up) for the active word spanning [wordTop] to
     * [wordBottom] in a viewport from [viewportTop] to [viewportBottom], or null to stay put.
     * [lineHeight] is one line of the transcript.
     */
    fun scrollBy(
        wordTop: Float,
        wordBottom: Float,
        viewportTop: Float,
        viewportBottom: Float,
        lineHeight: Float,
    ): Float? {
        if (wordBottom <= viewportTop || wordTop >= viewportBottom) return null
        val nearBottom = wordBottom > viewportBottom - MARGIN_LINES * lineHeight
        val aboveTop = wordTop < viewportTop
        if (!nearBottom && !aboveTop) return null
        val target = viewportTop + (viewportBottom - viewportTop) / 3
        val by = wordTop - target
        return by.takeIf { abs(it) >= 1f }
    }

    /**
     * Whether a phrase from [top] to [bottom] fits in the viewport whole; when it does, a new phrase
     * is brought in as before, with the previous one above it.
     */
    fun fits(top: Float, bottom: Float, viewportTop: Float, viewportBottom: Float): Boolean =
        bottom - top <= viewportBottom - viewportTop
}
