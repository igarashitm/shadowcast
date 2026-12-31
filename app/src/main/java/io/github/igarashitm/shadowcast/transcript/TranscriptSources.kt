package io.github.igarashitm.shadowcast.transcript

/**
 * Where an episode's transcript comes from. Both are kept side by side, so switching is instant
 * and needs no re-transcription: the publisher's transcript (timed in the feed, #21, synced with
 * the download's ads, #56, or untimed and timed on the device, #57) and the on-device one.
 */
enum class TranscriptSource(val key: String) {
    PUBLISHER("publisher"),
    DEVICE("device"),
    ;

    companion object {
        fun of(key: String?): TranscriptSource? = entries.firstOrNull { it.key == key }
    }
}

/** What an episode has, for choosing which transcript to show. */
data class SourceFacts(
    /** The feed links a publisher transcript (timed or untimed). */
    val publisherLinked: Boolean,
    /** That link has no timings (HTML or plain text), so it needs the on-device transcript to be timed. */
    val publisherUntimed: Boolean,
    /** A publisher transcript is saved and ready to show. */
    val publisherReady: Boolean,
    /** When loading the publisher transcript may be tried again after a failure; null when it hasn't failed. */
    val publisherRetryAtMs: Long?,
    /** What the user chose in the player, or null to let the app decide. */
    val choice: TranscriptSource?,
) {
    /**
     * The publisher's transcript is there or can be loaded as it is, so none has to be made on the
     * device: a saved one counts even when the feed no longer links it, while an untimed one still
     * needs the on-device transcript for its times.
     */
    val publisherSuffices: Boolean get() = publisherReady || (publisherLinked && !publisherUntimed)
}

/** Which transcript to show and what to do about the publisher's. */
data class SourceDecision(val show: TranscriptSource, val loadPublisher: Boolean, val timingPublisher: Boolean)

object TranscriptSources {
    /** A failed publisher load (often just offline) is tried again on an open this long after. */
    const val RETRY_AFTER_MS = 5 * 60_000L

    /**
     * The user's choice when it can be shown; otherwise the publisher's transcript when it's ready
     * (human-made, names spelled right), the on-device one while an untimed publisher transcript
     * waits for its timing, and on-device when there's nothing else. A publisher transcript that
     * isn't saved yet is loaded unless a recent failure says to wait.
     */
    fun decide(facts: SourceFacts, nowMs: Long): SourceDecision {
        val wantsPublisher = facts.choice != TranscriptSource.DEVICE && (facts.publisherLinked || facts.publisherReady)
        if (!wantsPublisher) {
            return SourceDecision(
                TranscriptSource.DEVICE,
                loadPublisher = false,
                timingPublisher = false,
            )
        }
        if (facts.publisherReady) {
            return SourceDecision(
                TranscriptSource.PUBLISHER,
                loadPublisher = false,
                timingPublisher = false,
            )
        }
        val mayLoad = facts.publisherRetryAtMs?.let { nowMs >= it } ?: true
        return when {
            facts.publisherUntimed -> SourceDecision(
                TranscriptSource.DEVICE,
                loadPublisher = mayLoad,
                timingPublisher = true,
            )

            mayLoad -> SourceDecision(TranscriptSource.PUBLISHER, loadPublisher = true, timingPublisher = false)

            else -> SourceDecision(TranscriptSource.DEVICE, loadPublisher = false, timingPublisher = false)
        }
    }

    /** The sources the player can offer: the publisher's when the feed links one or it's saved, on-device always. */
    fun available(facts: SourceFacts): List<TranscriptSource> = listOfNotNull(
        TranscriptSource.PUBLISHER.takeIf {
            facts.publisherLinked || facts.publisherReady
        },
        TranscriptSource.DEVICE,
    )
}
