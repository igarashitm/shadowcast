package io.github.igarashitm.shadowcast.transcript

/**
 * Pause to repeat (#66): after each phrase, playback pauses long enough to say it out loud,
 * then goes on. "Shadowing" in the code (this object, ShadowingController, the setting keys) is
 * this user-facing "Pause to repeat"; the names stayed to keep saved settings and controllers
 * working. This is the plain part, ticked by the playback service with the position, so it
 * works with the screen off; the service pauses, seeks and resumes as it says.
 */
object Shadowing {
    /** Gaps are never shorter than this, so even "Yes." leaves time to answer. */
    const val MIN_GAP_MS = 1_000L

    /**
     * How long a gap is: a multiple of the phrase's length (you need about as long to say it as it
     * took), or a fixed time.
     */
    enum class Gap(val factor: Double?, val fixedMs: Long?) {
        SHORTER(0.75, null),
        SAME(1.0, null),
        LONGER(1.5, null),
        FIXED_3S(null, 3_000),
        FIXED_5S(null, 5_000),
    }

    data class Settings(val gap: Gap = Gap.SAME, val twice: Boolean = false)

    fun gapMs(phrase: TranscriptSegment, gap: Gap): Long {
        gap.fixedMs?.let { return it }
        val factor = requireNotNull(gap.factor)
        return maxOf(MIN_GAP_MS, (factor * (phrase.endMs - phrase.startMs)).toLong())
    }

    /** Why a phrase end gets no gap. */
    enum class Skip(val why: String) {
        LOOP("the phrase loop is on"),
        LATE("crossed too late, or by a seek"),
        NO_WORDS("no words"),
        AD("an ad"),
    }

    /** What to do at a tick. */
    sealed interface Step {
        data object Continue : Step

        /** Play the phrase that just ended once more, from [startMs] (the first of "twice"). */
        data class Replay(val startMs: Long) : Step

        /** Pause for [ms], then play on. */
        data class Pause(val ms: Long) : Step
    }

    /**
     * Follows playback phrase by phrase and says when a phrase has just ended and what to do then.
     * A phrase's end counts only when playback crossed it in the last [LATE_MS] (not when a seek
     * jumped over it). No gap follows:
     * - while the phrase loop is on (the loop takes precedence and plays the phrase again itself);
     * - a phrase without words ("no speech recognized");
     * - a phrase inside an ad (#56), or right before one: playback runs through the ad into the
     *   content, and the gap comes after the content's first phrase.
     */
    class Tracker(
        private val settings: () -> Settings,
        /** Told why a phrase end that was reached gets no gap, for the debug log. */
        private val onSkip: (phrase: Int, reason: Skip) -> Unit = { _, _ -> },
    ) {
        private var lastEnded = -1
        private var replayed = -1

        /** The phrase whose end the last [Step.Pause] or [Step.Replay] was for. */
        var phrase: Int = -1
            private set

        /** After a seek, a new episode or the mode turned on: phrases before [positionMs] count as done. */
        fun reset(segments: List<TranscriptSegment>, positionMs: Long) {
            lastEnded = segments.indexOfLast { it.endMs <= positionMs }
            replayed = -1
        }

        fun tick(segments: List<TranscriptSegment>, ads: List<AdSpan>, looping: Boolean, positionMs: Long): Step {
            val ended = segments.indexOfLast { it.endMs <= positionMs }
            if (ended <= lastEnded) {
                if (ended < lastEnded) lastEnded = ended
                return Step.Continue
            }
            lastEnded = ended
            val phrase = segments[ended]
            val skip = when {
                looping -> Skip.LOOP
                positionMs - phrase.endMs > LATE_MS -> Skip.LATE
                phrase.words.isEmpty() -> Skip.NO_WORDS
                nearAd(phrase, segments.getOrNull(ended + 1), ads) -> Skip.AD
                else -> null
            }
            if (skip != null) {
                onSkip(phrase.index, skip)
                return Step.Continue
            }
            this.phrase = phrase.index
            val s = settings()
            if (s.twice && replayed != ended) {
                replayed = ended
                lastEnded = ended - 1
                return Step.Replay(phrase.startMs)
            }
            return Step.Pause(gapMs(phrase, s.gap))
        }

        private fun nearAd(phrase: TranscriptSegment, next: TranscriptSegment?, ads: List<AdSpan>): Boolean {
            val nextStart = next?.startMs ?: Long.MAX_VALUE
            return ads.any { ad ->
                (ad.startMs < phrase.endMs && ad.endMs > phrase.startMs) ||
                    (
                        ad.startMs >= phrase.endMs - AD_SLACK_MS &&
                            ad.startMs <= minOf(nextStart, phrase.endMs + AD_AHEAD_MS)
                        )
            }
        }

        private companion object {
            const val LATE_MS = 1_000L
            const val AD_SLACK_MS = 300L
            const val AD_AHEAD_MS = 5_000L
        }
    }
}
