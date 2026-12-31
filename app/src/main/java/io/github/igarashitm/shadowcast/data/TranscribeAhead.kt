package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.transcript.SourceFacts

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

    /** Whether an episode with these [facts] still has to be transcribed on the device. */
    fun needsTranscript(complete: Boolean, facts: SourceFacts): Boolean = !complete && !facts.publisherSuffices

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

    /**
     * The episode to work on in the background: none while the player's own episode is being
     * transcribed or synced ([busy]); else the next to transcribe ahead (when [enabled]), then
     * one to sync, then the next to transcribe again ([redo]). Episodes that [failed] in this
     * session are left out, so one bad file doesn't keep the queue busy.
     */
    fun next(
        queue: List<Candidate>,
        currentId: String?,
        busy: Boolean,
        enabled: Boolean,
        failed: Set<String>,
        redo: RetranscribeQueue,
    ): String? {
        if (busy) return null
        val usable = queue.filter { it.id !in failed }
        return (if (enabled) pick(usable, currentId) else null)
            ?: pickSync(usable, currentId)
            ?: redo.next(currentId, failed)
    }
}
