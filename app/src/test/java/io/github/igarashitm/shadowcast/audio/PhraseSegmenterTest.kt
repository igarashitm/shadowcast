package io.github.igarashitm.shadowcast.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhraseSegmenterTest {
    private val rate = 16_000

    private fun tone(ms: Int, amplitude: Double = 0.3): ShortArray = ShortArray(rate * ms / 1000) { i ->
        (sin(2 * PI * 220 * i / rate) * amplitude * Short.MAX_VALUE).toInt().toShort()
    }

    private fun silence(ms: Int): ShortArray = ShortArray(rate * ms / 1000)

    private fun run(vararg parts: ShortArray, chunk: Int = 1_024): List<Phrase> {
        val all = parts.reduce { a, b -> a + b }
        val seg = PhraseSegmenter()
        val out = mutableListOf<Phrase>()
        var i = 0
        while (i < all.size) {
            out += seg.feed(all.copyOfRange(i, minOf(i + chunk, all.size)))
            i += chunk
        }
        out += seg.flush()
        return out
    }

    @Test
    fun splitsAtPauses() {
        val phrases = run(silence(500), tone(2_500), silence(600), tone(3_000), silence(500))
        assertEquals(2, phrases.size)
        assertTrue("first voiced start ${phrases[0].voicedStartMs}", abs(phrases[0].voicedStartMs - 500) <= 40)
        assertTrue("second voiced start ${phrases[1].voicedStartMs}", abs(phrases[1].voicedStartMs - 3_600) <= 40)
        assertTrue(abs(phrases[1].voicedEndMs - 6_600) <= 40)
    }

    @Test
    fun shortPausesDoNotSplitShortPhrases() {
        // Speech bursts shorter than the 2 s minimum stay together.
        val phrases = run(tone(500), silence(400), tone(500), silence(400), tone(500), silence(500))
        assertEquals(1, phrases.size)
    }

    @Test
    fun silenceOnlyProducesNothing() {
        assertTrue(run(silence(5_000)).isEmpty())
    }

    @Test
    fun longSpeechIsCutAtMaximumLength() {
        val phrases = run(tone(40_000))
        assertTrue("got ${phrases.size}", phrases.size >= 3)
        phrases.forEach { assertTrue(it.endMs - it.startMs <= 15_000) }
        // Phrases tile the audio without gaps.
        phrases.zipWithNext().forEach { (a, b) -> assertEquals(a.endMs, b.startMs) }
    }

    @Test
    fun phraseSamplesMatchItsTimeRange() {
        val phrases = run(tone(2_500), silence(600), tone(2_500), silence(500))
        phrases.forEach { p ->
            assertEquals(p.endMs - p.startMs, p.samples.size * 1000L / rate)
        }
    }

    @Test
    fun startOffsetShiftsTimes() {
        val seg = PhraseSegmenter(startMs = 60_000)
        val phrases = seg.feed(silence(500) + tone(2_500) + silence(600)) + seg.flush()
        assertEquals(1, phrases.size)
        assertTrue("voiced start ${phrases[0].voicedStartMs}", abs(phrases[0].voicedStartMs - 60_500) <= 40)
    }

    @Test
    fun splitsPhraseAtQuietestMiddleFrame() {
        val samples = tone(3_000) + silence(200) + tone(3_000)
        val phrase = Phrase(0, 6_200, 0, 6_200, samples)
        val (first, second) = phrase.splitAtQuietest()!!
        assertTrue("cut at ${first.endMs}", first.endMs in 3_000L..3_200L)
        assertEquals(first.endMs, second.startMs)
        assertEquals(samples.size, first.samples.size + second.samples.size)
    }

    @Test
    fun shortPhraseIsNotSplit() {
        assertEquals(null, Phrase(0, 2_000, 0, 2_000, tone(2_000)).splitAtQuietest())
    }

    @Test
    fun sliceKeepsTheSamplesAndClampsTheVoicedSpan() {
        val phrase = Phrase(1_000, 3_000, 1_200, 2_800, ShortArray(32_000) { (it / 16).toShort() })
        val middle = phrase.slice(1_500, 2_000)

        assertEquals(1_500L, middle.startMs)
        assertEquals(2_000L, middle.endMs)
        assertEquals(1_500L, middle.voicedStartMs)
        assertEquals(2_000L, middle.voicedEndMs)
        assertEquals(8_000, middle.samples.size)
        assertEquals(500.toShort(), middle.samples.first())

        val clamped = phrase.slice(0, 9_000)
        assertEquals(1_000L, clamped.startMs)
        assertEquals(3_000L, clamped.endMs)
        assertEquals(1_200L, clamped.voicedStartMs)
        assertEquals(32_000, clamped.samples.size)
    }
}
