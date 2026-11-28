package io.github.igarashitm.shadowcast.speaker

/**
 * Decides whether to embed each phrase's voice right away or later (#41). On the TB336FU,
 * embedding took 0.2–1 s per phrase, but 4–6 s while a second episode transcribed and a download
 * ran: inline, that alone can push transcription behind playback. So while recognition plus
 * embedding over the last [window] phrases takes more than [maxFactor] of their audio time,
 * phrases are recognized without an embedding (they keep the previous speaker for now) and are
 * embedded in a pass after transcription; embedding inline resumes once recognition alone leaves
 * room for the last measured embedding cost again ([resumeFactor]). Every [probeEvery]th phrase is
 * still embedded while deferring, so that cost is measured again when the load goes away.
 */
class EmbeddingPacer(
    private val window: Int = 10,
    private val maxFactor: Double = 0.8,
    private val resumeFactor: Double = 0.6,
    private val probeEvery: Int = 10,
) {
    private var sinceProbe = 0
    private val recent = ArrayDeque<Triple<Long, Long, Long>>()
    private var lastEmbedFactor = 0.0
    private var deferring = false

    /** Phrases left without an embedding so far. */
    var deferred: Int = 0
        private set

    /** Whether to embed the next phrase now. */
    fun embedNow(): Boolean = !deferring || sinceProbe >= probeEvery - 1

    /** Records one phrase: its audio time, recognition time and embedding time (0 when deferred). */
    fun record(audioMs: Long, recognitionMs: Long, embeddingMs: Long, embedded: Boolean) {
        if (audioMs <= 0) return
        if (!embedded) deferred++
        sinceProbe = if (embedded) 0 else sinceProbe + 1
        recent.addLast(Triple(audioMs, recognitionMs, embeddingMs))
        while (recent.size > window) recent.removeFirst()
        val audio = recent.sumOf { it.first }.toDouble()
        val recognition = recent.sumOf { it.second } / audio
        if (embedded) lastEmbedFactor = embeddingMs.toDouble() / audioMs
        deferring = if (deferring) {
            recognition + lastEmbedFactor > resumeFactor
        } else {
            recent.size == window && recognition + recent.sumOf { it.third } / audio > maxFactor
        }
    }
}
