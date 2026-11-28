package io.github.igarashitm.shadowcast.speaker

/** Turns a stretch of 16 kHz mono speech into a voice embedding; similar voices give similar vectors. */
interface SpeakerEmbedder : AutoCloseable {
    /** The embedding of [samples], or null if they're too short for the model. */
    fun embed(samples: ShortArray): FloatArray?
}

/**
 * Speaker labelling for one transcription: the model, the speakers found so far, the pacing of
 * embeddings, and the phrase voices recorded since the transcriber last took them ([takeVoices]),
 * to be saved for the final pass.
 */
class SpeakerLabeling(
    val embedder: SpeakerEmbedder,
    val tracker: SpeakerTracker,
    val pacer: EmbeddingPacer = EmbeddingPacer(),
) {
    val voices = mutableListOf<PhraseVoice>()

    fun takeVoices(): List<PhraseVoice> = voices.toList().also { voices.clear() }
}
