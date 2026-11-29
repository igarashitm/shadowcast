package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.debug.Logger
import io.github.igarashitm.shadowcast.speaker.EmbeddingPacer
import io.github.igarashitm.shadowcast.speaker.EmbeddingWindow
import io.github.igarashitm.shadowcast.speaker.PhraseVoice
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
    /**
     * [segment] with names fixed and its speaker labelled; [recognitionMs] is how long recognizing
     * the phrase took, which decides with the embedding time whether embeddings wait
     * ([EmbeddingPacer]).
     */
    fun finish(phrase: Phrase, segment: TranscriptSegment, recognitionMs: Long = 0): TranscriptSegment =
        labelled(phrase, corrected(segment), recognitionMs)

    private fun corrected(segment: TranscriptSegment): TranscriptSegment {
        val (fixed, changes) = corrector?.correct(segment) ?: return segment
        for (change in changes) log.i("  name: \"${change.from}\" → \"${change.to}\" (from the episode's metadata)")
        return fixed
    }

    /**
     * Gives [segment] the speaker of its audio, when speaker labels are on (see [SpeakerTracker]),
     * and records the phrase's voice for the final pass ([SpeakerLabeling.voices]). While the
     * pacer defers embeddings, the phrase keeps the previous speaker for now and is embedded later.
     */
    private fun labelled(phrase: Phrase, segment: TranscriptSegment, recognitionMs: Long): TranscriptSegment {
        val labeling = speakers ?: return segment
        if (segment.words.isEmpty()) return segment
        val durationMs = phrase.endMs - phrase.startMs
        val embedNow = labeling.pacer.embedNow()
        val started = clock()
        val embedding = if (!embedNow) {
            null
        } else {
            try {
                labeling.embedder.embed(EmbeddingWindow.middle(phrase.samples))
            } catch (e: Exception) {
                log.w("Speaker embedding failed for phrase at ${phrase.startMs} ms", e)
                null
            }
        }
        val tookMs = clock() - started
        val wasDeferring = !embedNow
        labeling.pacer.record(durationMs, recognitionMs, if (embedNow) tookMs else 0, embedded = embedNow)
        if (labeling.pacer.embedNow() == wasDeferring) {
            log.i(
                if (wasDeferring) {
                    "  speaker embeddings inline again"
                } else {
                    "  speaker embeddings deferred to after transcription: recognition plus embedding fell behind"
                },
            )
        }
        labeling.voices += PhraseVoice(segment.index, phrase.startMs, phrase.endMs, embedding)
        val assignment = labeling.tracker.assign(embedding, durationMs)
        log.i(
            "  speaker ${assignment.speaker ?: "-"} of ${labeling.tracker.count}" +
                (assignment.similarity?.let { " (similarity %.2f)".format(it) } ?: "") +
                if (embedNow) " in $tookMs ms" else " (embedding deferred)",
        )
        return assignment.speaker?.let { segment.copy(speaker = SpeakerTracker.label(it)) } ?: segment
    }
}
