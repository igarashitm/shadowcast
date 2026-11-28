package io.github.igarashitm.shadowcast.speaker

/** Turns a stretch of 16 kHz mono speech into a voice embedding; similar voices give similar vectors. */
interface SpeakerEmbedder : AutoCloseable {
    /** The embedding of [samples], or null if they're too short for the model. */
    fun embed(samples: ShortArray): FloatArray?
}

/** Speaker labelling for one transcription: the model and the speakers found so far. */
class SpeakerLabeling(val embedder: SpeakerEmbedder, val tracker: SpeakerTracker)
