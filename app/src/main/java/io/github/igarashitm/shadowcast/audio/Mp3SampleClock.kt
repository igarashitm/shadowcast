package io.github.igarashitm.shadowcast.audio

/**
 * Exact times for an MP3 player's samples from an [Mp3Index] (#67).
 *
 * An extractor dates the first sample after a seek with its own seeker, a table of contents or a
 * constant-bitrate guess, and counts on from there, so in a VBR file every later time is off by
 * the same error. [timeUs] replaces a sample's time with the index's time for the frame starting
 * at its byte offset; a sample the index doesn't know (junk the extractor read differently) keeps
 * its time, shifted by the last correction, which is the error the extractor carries since the
 * seek.
 */
class Mp3SampleClock(private val index: Mp3Index) {
    private var correctionUs = 0L

    fun timeUs(startOffset: Long, extractorTimeUs: Long): Long {
        val exact = index.timeAt(startOffset)
        if (exact != null) correctionUs = exact - extractorTimeUs
        return extractorTimeUs + correctionUs
    }
}
