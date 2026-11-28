package io.github.igarashitm.shadowcast.data

/**
 * Chooses which Up Next episode to transcribe while the app is open and otherwise idle, so the next
 * episode usually has its transcript ready when it starts. ML Kit only runs in the foreground and a
 * one-hour episode takes 8 to 15 minutes, so only the first [LIMIT] episodes after the current one
 * are considered, to save battery.
 */
object TranscribeAhead {
    const val LIMIT = 2

    /**
     * What the choice needs to know about a queued episode. [needsSync]: its publisher transcript
     * is loaded but not yet synced with this download's audio (#56).
     */
    data class Candidate(
        val id: String,
        val downloaded: Boolean,
        val needsTranscript: Boolean,
        val needsSync: Boolean = false,
    )

    /** The first downloaded episode among the next [limit] in [queue] that still needs a transcript. */
    fun pick(queue: List<Candidate>, currentId: String?, limit: Int = LIMIT): String? = queue
        .filter { it.id != currentId }
        .take(limit)
        .firstOrNull { it.downloaded && it.needsTranscript }
        ?.id

    /** Like [pick], for the first episode whose publisher transcript still needs syncing with its audio. */
    fun pickSync(queue: List<Candidate>, currentId: String?, limit: Int = LIMIT): String? = queue
        .filter { it.id != currentId }
        .take(limit)
        .firstOrNull { it.downloaded && it.needsSync }
        ?.id
}
