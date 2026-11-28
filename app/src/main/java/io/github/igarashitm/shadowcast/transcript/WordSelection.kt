package io.github.igarashitm.shadowcast.transcript

/**
 * A run of transcript words selected for lookup, by their global word indices, so a selection can
 * cross phrase boundaries. [anchor] is the end that stays put while dragging.
 *
 * At most [MAX_WORDS] words: enough for idioms and short clauses, and well inside the lookup
 * prompt's context budget.
 */
data class WordSelection(val anchor: Int, val first: Int, val last: Int) {
    val range: IntRange get() = first..last

    /** Dragging from the anchor to [index] selects everything in between. */
    fun dragTo(index: Int): WordSelection = if (index >= anchor) {
        WordSelection(anchor, anchor, minOf(index, anchor + MAX_WORDS - 1))
    } else {
        WordSelection(anchor, maxOf(index, anchor - MAX_WORDS + 1), anchor)
    }

    /**
     * Tapping a word moves the nearer end of the selection to it, extending or shrinking it; the
     * other end becomes the anchor for further drags.
     */
    fun adjust(index: Int): WordSelection {
        val moveFirst = when {
            index < first -> true
            index > last -> false
            else -> index - first <= last - index
        }
        return if (moveFirst) {
            WordSelection(
                last,
                last,
                last,
            ).dragTo(index)
        } else {
            WordSelection(first, first, first).dragTo(index)
        }
    }

    companion object {
        const val MAX_WORDS = 20

        fun start(index: Int) = WordSelection(index, index, index)
    }
}

/** Where a word is drawn on screen, for finding the word under a finger. */
data class WordBox(val index: Int, val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * The word under ([x], [y]), or the nearest one on the closest line when the point falls between
 * words, so dragging across the gaps of a wrapped line keeps selecting. Null when nothing is near.
 */
fun wordAt(boxes: Collection<WordBox>, x: Float, y: Float): Int? {
    if (boxes.isEmpty()) return null
    boxes.firstOrNull { x >= it.left && x <= it.right && y >= it.top && y <= it.bottom }?.let { return it.index }
    val lineDistance = { box: WordBox ->
        if (y < box.top) {
            box.top - y
        } else if (y > box.bottom) {
            y - box.bottom
        } else {
            0f
        }
    }
    val closest = boxes.minOf(lineDistance)
    if (closest > MAX_LINE_DISTANCE) return null
    return boxes.filter { lineDistance(it) == closest }
        .minBy { box ->
            if (x < box.left) {
                box.left - x
            } else if (x > box.right) {
                x - box.right
            } else {
                0f
            }
        }
        .index
}

private const val MAX_LINE_DISTANCE = 48f
