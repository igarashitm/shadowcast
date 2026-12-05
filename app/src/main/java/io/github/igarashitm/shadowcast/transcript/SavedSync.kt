package io.github.igarashitm.shadowcast.transcript

/**
 * How a saved publisher transcript is shown (#56): in audio time when this download was synced,
 * otherwise as published until it is. A saved sync counts only for the file it was made for (its
 * key), since a new download can carry different ads; one that doesn't fit the transcript or the
 * audio anymore is dropped and the transcript synced again.
 */
object SavedSync {
    sealed interface View {
        val segments: List<TranscriptSegment>

        /** Nothing to sync: shown as it is, with the ads [map] of a transcript timed on the device, if any. */
        data class AsIs(override val segments: List<TranscriptSegment>, val map: TimeMap?) : View

        /** Synced with this download: the transcript in audio time, through [map]. */
        data class Synced(override val segments: List<TranscriptSegment>, val map: TimeMap) : View

        /** Syncing this download failed before; shown as published. */
        data class Failed(override val segments: List<TranscriptSegment>) : View

        /** Shown as published until it's synced; [discarded] says what was wrong with a saved sync dropped for it. */
        data class NeedsSync(override val segments: List<TranscriptSegment>, val discarded: String? = null) : View
    }

    /**
     * The view of [raw], a transcript from [engine] with the saved [alignment], for an episode of
     * [durationMs] whose audio file, if downloaded ([hasAudio]), has the key [fileKey] (null when unreadable).
     */
    suspend fun view(
        engine: String?,
        alignment: String?,
        raw: List<TranscriptSegment>,
        durationMs: Long,
        hasAudio: Boolean,
        fileKey: suspend () -> String?,
    ): View {
        if (engine == PublisherTranscript.TIMED_ON_DEVICE) {
            val ads = AlignmentCodec.decode(alignment)?.map?.ads.orEmpty()
            return View.AsIs(raw, TimeMap(listOf(TimeMap.Piece(0, 0)), ads).takeIf { ads.isNotEmpty() })
        }
        if (!PublisherTranscript.isTimedByPublisher(engine) || raw.isEmpty() || !hasAudio) return View.AsIs(raw, null)
        val stored = AlignmentCodec.decode(alignment)
        if (stored == null || stored.key != fileKey()) return View.NeedsSync(raw)
        val map = stored.map ?: return View.Failed(raw)
        val problem = map.problem(raw.last().endMs, durationMs) ?: return View.Synced(map.apply(raw), map)
        return View.NeedsSync(raw, discarded = problem)
    }
}
