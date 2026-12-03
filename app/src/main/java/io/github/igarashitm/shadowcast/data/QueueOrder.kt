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
     * [ids] with [id] (queued or not) at the top (#78): starting playback makes an episode the one
     * being listened to, which is what the top of Up Next means.
     */
    fun playNow(ids: List<String>, id: String): List<String> = listOf(id) + (ids - id)

    /**
     * Where a new download goes for [mode] (#78): at the end, or for [QueueMode.Front] right
     * behind the top episode (the one being listened to), or first when Up Next is empty. Several
     * new episodes behind the top keep newest first by [publishedAt] (null counts as oldest), so a
     * refresh that brings a few lines them up the same way whatever order they finish
     * downloading. Null for [QueueMode.Off].
     */
    fun add(ids: List<String>, id: String, mode: QueueMode, publishedAt: (String) -> Long?): List<String>? =
        when (mode) {
            QueueMode.Off -> null

            QueueMode.End -> if (id in ids) ids else ids + id

            QueueMode.Front -> when {
                id in ids -> ids

                ids.isEmpty() -> listOf(id)

                else -> {
                    val own = publishedAt(id) ?: Long.MIN_VALUE
                    var at = 1
                    while (at < ids.size && (publishedAt(ids[at]) ?: Long.MIN_VALUE) > own) at++
                    ids.toMutableList().apply { add(at, id) }
                }
            }
        }
}
