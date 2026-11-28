package io.github.igarashitm.shadowcast.audio

/**
 * Where decoding resumes when transcription continues part-way through a file.
 *
 * `MediaExtractor.seekTo` is exact for formats with sample tables (MP4/M4A, Ogg, FLAC), but for
 * MP3 it maps time to a byte offset through the Xing/VBRI table of contents or a constant-bitrate
 * guess, and then reports the estimated time as the sample time. In a VBR episode that lands
 * seconds away, and every phrase after the resume point is shifted by the error. So MP3 isn't
 * seeked at all: [skipTo] walks the frames from the start without decoding them, which counts
 * their exact times, and stops [PREROLL_US] before the target so the decoder warms up (MP3 frames
 * borrow bits from earlier ones); the decoder's output is trimmed to the exact start afterwards.
 */
object DecodeResume {
    const val PREROLL_US = 100_000L

    fun seeksExactly(mime: String): Boolean = !mime.equals("audio/mpeg", ignoreCase = true)

    /**
     * Advances an extractor until its next sample is within [PREROLL_US] of [fromMs]: [sampleTimeUs]
     * is the current sample's time (negative at the end), [advance] moves to the next sample and
     * returns false at the end. Returns how many samples were skipped.
     */
    fun skipTo(fromMs: Long, sampleTimeUs: () -> Long, advance: () -> Boolean): Int {
        val target = fromMs * 1000 - PREROLL_US
        var skipped = 0
        while (true) {
            val time = sampleTimeUs()
            if (time < 0 || time >= target || !advance()) return skipped
            skipped++
        }
    }
}
