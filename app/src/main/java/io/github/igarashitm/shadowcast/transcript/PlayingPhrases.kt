package io.github.igarashitm.shadowcast.transcript

/** The phrases of an episode in audio time and its inserted ads (#56), for the playback service. */
data class PlayingPhrases(
    val episodeId: String,
    val segments: List<TranscriptSegment>,
    val ads: List<AdSpan> = emptyList(),
)

/**
 * One answer to "what are the phrases of the playing episode", for phrase buttons and hands-free
 * shadowing (#66) in the playback service, whether or not the player screen exists: with the
 * screen off through Up Next, or an episode started from Android Auto (#48), there is no view model.
 *
 * The service reads the episode's transcript from the store ([fromStore]) with the same source
 * decision as the player ([TranscriptSources]); the player's view model, when it's alive, also hands
 * over what it shows, which may be fresher. [merge] picks one by episode and richness.
 */
object PhraseSourcing {
    /**
     * [episodeId]'s phrases from what's stored, in audio time, the way the player shows them:
     * - the on-device transcript ([device]) when [show] says so;
     * - a publisher transcript timed on the device (#57) as it is, with the ads its alignment found;
     * - a publisher transcript with its own timings only through a valid saved sync for this very
     *   file ([alignment] whose key is [fileKey] and whose map passes [TimeMap.problem]), mapped
     *   into audio time with its ads; without one its times are the publisher's, not this audio's,
     *   so the on-device transcript is used instead (empty while there is none).
     */
    fun fromStore(
        episodeId: String,
        show: TranscriptSource,
        publisherEngine: String?,
        publisher: List<TranscriptSegment>,
        device: List<TranscriptSegment>,
        alignment: StoredAlignment?,
        fileKey: String?,
        durationMs: Long,
    ): PlayingPhrases {
        val onDevice = PlayingPhrases(episodeId, device)
        if (show != TranscriptSource.PUBLISHER || publisher.isEmpty()) return onDevice
        if (publisherEngine == PublisherTranscript.TIMED_ON_DEVICE) {
            return PlayingPhrases(episodeId, publisher, alignment?.map?.ads.orEmpty())
        }
        if (!PublisherTranscript.isTimedByPublisher(publisherEngine)) return PlayingPhrases(episodeId, publisher)
        val map = alignment?.takeIf { it.key == fileKey }?.map ?: return onDevice
        if (map.problem(publisher.last().endMs, durationMs) != null) return onDevice
        return PlayingPhrases(episodeId, map.apply(publisher), map.ads)
    }

    /**
     * The phrases for [playingId]: of [view] (the player's) and [stored] (the service's own), only
     * those of the playing episode count; of two, the one reaching further into the episode, the
     * player's on a tie, as it is what the user sees (it may hold phrases not saved yet).
     */
    fun merge(playingId: String?, view: PlayingPhrases?, stored: PlayingPhrases?): PlayingPhrases? {
        val candidates = listOfNotNull(view, stored).filter { playingId != null && it.episodeId == playingId }
        return candidates.maxWithOrNull(
            compareBy<PlayingPhrases>({
                it.segments.lastOrNull()?.endMs ?: -1L
            }, { it.segments.size }).thenBy {
                if (it ===
                    view
                ) {
                    1
                } else {
                    0
                }
            },
        )
    }
}
