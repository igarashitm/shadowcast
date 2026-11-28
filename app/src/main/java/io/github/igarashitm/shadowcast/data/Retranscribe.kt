package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.transcript.PublisherTranscript

/**
 * Episodes waiting to be transcribed again, e.g. after switching the transcription engine (#30).
 *
 * An episode stays [pending], keeping its old transcript, until its turn comes; then it is reset
 * (transcript, translations and speaker labels, as with the player's Re-transcribe) and becomes
 * [started] until its new transcript is complete. So [cancel] drops only the pending ones: every
 * episode already reset finishes, and none loses its transcript without getting a new one.
 */
data class RetranscribeQueue(val pending: List<String> = emptyList(), val started: List<String> = emptyList()) {
    val size: Int get() = pending.size + started.size

    val isEmpty: Boolean get() = size == 0

    fun isPending(id: String): Boolean = id in pending

    fun isStarted(id: String): Boolean = id in started

    /** Appends [ids] in order, skipping those already queued. */
    fun add(ids: List<String>): RetranscribeQueue =
        copy(pending = pending + ids.distinct().filter { it !in pending && it !in started })

    /** A pending episode was reset and is being transcribed again; others are left alone. */
    fun start(id: String): RetranscribeQueue =
        if (id !in pending) this else copy(pending = pending - id, started = started + id)

    /** Its new transcript is complete, or it can't be transcribed. */
    fun finish(id: String): RetranscribeQueue = copy(pending = pending - id, started = started - id)

    fun cancel(): RetranscribeQueue = copy(pending = emptyList())

    /**
     * The next episode to work on in the background: one already started first, so a reset
     * transcript is finished before another is thrown away, then the pending ones in order. Never
     * [currentId], which the player transcribes itself, nor one that [failed] in this session.
     */
    fun next(currentId: String?, failed: Set<String> = emptySet()): String? =
        (started + pending).firstOrNull { it != currentId && it !in failed }
}

/** Which episodes can be transcribed again on the device. */
object Retranscribe {
    /** What choosing needs to know about an episode. */
    data class Candidate(val id: String, val downloaded: Boolean, val transcribedMs: Long, val engine: String?)

    /**
     * Downloaded episodes with an on-device transcript (complete or not), in the given order.
     * Publisher transcripts are left alone; one the user replaced with an on-device transcript
     * carries that engine and is included.
     */
    fun eligible(episodes: List<Candidate>): List<String> = episodes
        .filter { it.downloaded && it.transcribedMs > 0 && !PublisherTranscript.isFromPublisher(it.engine) }
        .map { it.id }

    /** The eligible episodes made with [engine] (null: made before engines were recorded). */
    fun madeWith(episodes: List<Candidate>, engine: String?): List<String> =
        eligible(episodes.filter { it.engine == engine })

    /** How many eligible episodes each engine made, most first. */
    fun engines(episodes: List<Candidate>): List<Pair<String?, Int>> {
        val ids = eligible(episodes).toSet()
        return episodes.filter { it.id in ids }
            .groupingBy { it.engine }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }
    }
}

fun Episode.retranscribeCandidate() = Retranscribe.Candidate(id, uri != null, transcribedMs, transcriptEngine)

/** What the re-transcription queue is doing, for the podcast page and Settings. */
data class RetranscriptionStatus(val left: Int, val currentTitle: String?, val percent: Int?) {
    val text: String
        get() {
            val waiting = if (currentTitle == null) left else left - 1
            val current = currentTitle?.let { title -> "Re-transcribing “$title”" + (percent?.let { " $it%" } ?: "") }
            val rest = when {
                waiting <= 0 -> null
                current == null -> "$waiting ${if (waiting == 1) "episode" else "episodes"} to re-transcribe"
                else -> "$waiting more waiting"
            }
            return listOfNotNull(current, rest).joinToString(" · ") + " (while Shadowcast is open)"
        }

    companion object {
        /** The status of [queue] while [running] (the background job's episode, if any) is transcribed. */
        fun of(queue: RetranscribeQueue, running: Episode?): RetranscriptionStatus? {
            if (queue.isEmpty) return null
            val current = running?.takeIf { queue.isStarted(it.id) }
            val percent = current?.takeIf { it.durationMs > 0 }
                ?.let { (it.transcribedMs * 100 / it.durationMs).toInt().coerceIn(0, 99) }
            return RetranscriptionStatus(queue.size, current?.title, percent)
        }
    }
}
