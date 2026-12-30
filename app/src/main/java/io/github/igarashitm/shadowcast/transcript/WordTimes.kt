package io.github.igarashitm.shadowcast.transcript

/**
 * How far a transcript's word starts can be trusted. Nothing saves this per word or phrase, so it
 * comes from the transcript's label, and whatever isn't known to be measured counts as estimated.
 */
enum class WordTimes {
    /** Parakeet's own token times. */
    MEASURED,

    /**
     * Spread over the phrase by word length ([WordTimingEstimator]): ML Kit's, WebVTT's and SRT's.
     * Also a publisher's JSON, whose segments may be words or sentences, and a publisher's text
     * timed on the device, whose times come from either engine and are partly interpolated.
     */
    ESTIMATED,
    ;

    companion object {
        /** What the label of every Parakeet transcript starts with. */
        const val PARAKEET = "Parakeet"

        /** For a transcript made by [engine], its saved label, e.g. "Parakeet 0.6B" or "ML Kit Basic". */
        fun of(engine: String?): WordTimes = if (engine?.startsWith(PARAKEET) == true) MEASURED else ESTIMATED
    }
}
