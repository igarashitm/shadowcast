package io.github.igarashitm.shadowcast.data

/** Where new downloads of a podcast join Up Next. */
enum class QueueMode { End, Front, Off }

/**
 * Up Next reordering on lists of episode ids in play order. The store saves the result as fresh
 * positions, so the operations stay simple list edits.
 */
object QueueOrder {
    /** [ids] with [id] moved to [toIndex] (clamped). */
    fun move(ids: List<String>, id: String, toIndex: Int): List<String> {
        if (id !in ids) return ids
        val rest = ids - id
        return rest.toMutableList().apply { add(toIndex.coerceIn(0, rest.size), id) }
    }

    /**
     * [ids] with [id] (queued or not) placed to play next: right after [currentId] when that is the
     * episode being played and is queued, otherwise first.
     */
    fun playNext(ids: List<String>, id: String, currentId: String?): List<String> {
        val rest = ids - id
        val at = currentId?.takeIf { it != id }?.let { rest.indexOf(it) + 1 } ?: 0
        return rest.toMutableList().apply { add(at.coerceAtLeast(0), id) }
    }

    /** [ids] with [id] (queued or not) moved to the end. */
    fun playLast(ids: List<String>, id: String): List<String> = (ids - id) + id

    /**
     * Where a new download goes for [mode]: at the end, or at the front but after an episode
     * that has been started (it is probably the one being listened to). Null for [QueueMode.Off].
     */
    fun add(ids: List<String>, id: String, mode: QueueMode, firstStarted: Boolean): List<String>? = when (mode) {
        QueueMode.Off -> null

        QueueMode.End -> if (id in ids) ids else ids + id

        QueueMode.Front -> if (id in
            ids
        ) {
            ids
        } else {
            ids.toMutableList().apply { add(if (firstStarted && ids.isNotEmpty()) 1 else 0, id) }
        }
    }
}
