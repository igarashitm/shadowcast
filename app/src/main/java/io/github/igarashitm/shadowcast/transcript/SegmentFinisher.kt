package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.debug.Logger
import io.github.igarashitm.shadowcast.speaker.SpeakerLabeling
import io.github.igarashitm.shadowcast.speaker.SpeakerTracker

/**
 * The steps every engine's recognized phrase goes through before it is saved: names fixed from the
 * episode's metadata ([NameCorrector], #22/#45) and the speaker labelled from the phrase's voice
 * ([SpeakerTracker], #36). Shared, so ML Kit and Parakeet output get exactly the same treatment.
 */
class SegmentFinisher(
    private val corrector: NameCorrector?,
    private val speakers: SpeakerLabeling?,
    private val log: Logger,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun finish(phrase: Phrase, segment: TranscriptSegment): TranscriptSegment = labelled(phrase, corrected(segment))

    private fun corrected(segment: TranscriptSegment): TranscriptSegment {
        val (fixed, changes) = corrector?.correct(segment) ?: return segment
        for (change in changes) log.i("  name: \"${change.from}\" → \"${change.to}\" (from the episode's metadata)")
        return fixed
    }

    /** Gives [segment] the speaker of its audio, when speaker labels are on (see [SpeakerTracker]). */
    private fun labelled(phrase: Phrase, segment: TranscriptSegment): TranscriptSegment {
        val labeling = speakers ?: return segment
        if (segment.words.isEmpty()) return segment
        val started = clock()
        val embedding = try {
            labeling.embedder.embed(phrase.samples)
        } catch (e: Exception) {
            log.w("Speaker embedding failed for phrase at ${phrase.startMs} ms", e)
            null
        }
        val assignment = labeling.tracker.assign(embedding, phrase.endMs - phrase.startMs)
        log.i(
            "  speaker ${assignment.speaker ?: "-"} of ${labeling.tracker.count}" +
                (assignment.similarity?.let { " (similarity %.2f)".format(it) } ?: "") +
                " in ${clock() - started} ms",
        )
        return assignment.speaker?.let { segment.copy(speaker = SpeakerTracker.label(it)) } ?: segment
    }
}
