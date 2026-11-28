package io.github.igarashitm.shadowcast.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DecodeResumeTest {
    /** An extractor over frames of [frameUs] each; MP3 frames have a fixed duration whatever their bitrate. */
    private class Frames(private val count: Int, private val frameUs: Long = 26_122) {
        var index = 0
        val advances get() = index

        fun sampleTime(): Long = if (index < count) index * frameUs else -1

        fun advance(): Boolean {
            if (index >= count) return false
            index++
            return index < count
        }
    }

    @Test
    fun mp3IsWalkedAndOtherFormatsSeek() {
        assertFalse(DecodeResume.seeksExactly("audio/mpeg"))
        assertFalse(DecodeResume.seeksExactly("AUDIO/MPEG"))
        assertTrue(DecodeResume.seeksExactly("audio/mp4a-latm"))
        assertTrue(DecodeResume.seeksExactly("audio/vorbis"))
        assertTrue(DecodeResume.seeksExactly("audio/flac"))
    }

    @Test
    fun stopsJustBeforeTheTargetWhateverTheFrameSizes() {
        val frames = Frames(count = 200_000)
        val fromMs = 45L * 60 * 1000
        val skipped = DecodeResume.skipTo(fromMs, frames::sampleTime, frames::advance)

        val landedUs = frames.sampleTime()
        assertEquals(skipped, frames.advances)
        assertTrue("landed at $landedUs", landedUs >= fromMs * 1000 - DecodeResume.PREROLL_US)
        assertTrue("landed at $landedUs", landedUs < fromMs * 1000 - DecodeResume.PREROLL_US + 26_122)
    }

    @Test
    fun startOfFileSkipsNothing() {
        val frames = Frames(count = 10)
        assertEquals(0, DecodeResume.skipTo(0, frames::sampleTime, frames::advance))
        assertEquals(0, DecodeResume.skipTo(50, frames::sampleTime, frames::advance))
    }

    @Test
    fun aTargetPastTheEndStopsAtTheEnd() {
        val frames = Frames(count = 10)
        assertEquals(9, DecodeResume.skipTo(60_000, frames::sampleTime, frames::advance))
        assertEquals(-1, frames.sampleTime())
    }
}
