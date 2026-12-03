package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.debug.RecordingLogger
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptAlignmentTest {
    private val log = RecordingLogger()
    private val spacing = 400L

    /** A 40-minute transcript of distinct words, one every 400 ms. */
    private val transcriptMs = 40 * 60_000L
    private val transcript = (0 until (transcriptMs / spacing).toInt()).map { TimedWord("word$it", it * spacing) }

    /**
     * The audio of [transcript] with [ads] (audio start, length) inserted. The sampler hears the
     * transcript's words at their shifted times, and ad words during ads; with [noise], nothing matches.
     */
    private inner class Audio(val ads: List<Pair<Long, Long>>, val noise: Boolean = false) : AudioSampler {
        val durationMs = transcriptMs + ads.sumOf { it.second }
        var calls = 0

        override suspend fun words(fromMs: Long, durationMs: Long): List<TimedWord> {
            calls++
            return (fromMs until fromMs + durationMs step spacing).mapNotNull { t ->
                val ad = ads.indexOfFirst { (start, length) -> t >= start && t < start + length }
                when {
                    noise -> TimedWord("noise${t / spacing}", t)

                    ad >= 0 -> TimedWord("buy${t / spacing}", t)

                    else -> transcript.getOrNull(
                        (
                            (
                                t - ads.filter {
                                    it.first <= t
                                }.sumOf { it.second }
                                ) / spacing
                            ).toInt(),
                    )
                        ?.let { TimedWord(it.text, t) }
                }
            }
        }
    }

    private suspend fun align(audio: Audio) = TranscriptAligner(transcript, audio.durationMs, audio, log).align()

    private fun assertNear(expected: Long, actual: Long, tolerance: Long = 1_500) =
        assertTrue("expected $expected ± $tolerance, was $actual", abs(expected - actual) <= tolerance)

    private fun abs(v: Long) = if (v < 0) -v else v

    @Test
    fun anAdFreeEpisodeIsLeftAsItIsAfterThreeSamples() = runTest {
        val audio = Audio(emptyList())
        val result = align(audio) as Alignment.Aligned

        assertTrue(result.map.isIdentity)
        assertEquals(3, audio.calls)
        assertEquals(3 * TranscriptAligner.SAMPLE_MS, result.recognizedMs)
    }

    @Test
    fun aPreRollIsFoundAndShiftsEverything() = runTest {
        val audio = Audio(listOf(0L to 60_000L))
        val result = align(audio) as Alignment.Aligned

        assertEquals(1, result.map.ads.size)
        assertNear(0, result.map.ads.single().startMs)
        assertNear(60_000, result.map.ads.single().endMs)
        assertNear(60_000L, result.map.toAudio(0))
        assertNear(60_000L + 30 * 60_000L, result.map.toAudio(30 * 60_000L))
        assertTrue("cost ${result.recognizedMs}", result.recognizedMs * 100 / audio.durationMs < 6)
    }

    @Test
    fun aPreRollAndAMidRollAreBothMarked() = runTest {
        val audio = Audio(listOf(0L to 30_000L, 20 * 60_000L to 90_000L))
        val result = align(audio) as Alignment.Aligned

        assertEquals(2, result.map.ads.size)
        assertNear(20 * 60_000L, result.map.ads[1].startMs)
        assertNear(20 * 60_000L + 90_000, result.map.ads[1].endMs)
        assertNear(30_000L + 10 * 60_000L, result.map.toAudio(10 * 60_000L))
        assertNear(120_000L + 30 * 60_000L, result.map.toAudio(30 * 60_000L))
    }

    @Test
    fun severalMidRollsArePinnedToWithinASecondOrSo() = runTest {
        val breaks = listOf(5 * 60_000L to 45_000L, 17 * 60_000L to 60_000L, 31 * 60_000L to 30_000L)
        val result = align(Audio(breaks)) as Alignment.Aligned

        assertEquals(3, result.map.ads.size)
        for ((ad, expected) in result.map.ads.zip(breaks)) {
            assertNear(expected.first, ad.startMs)
            assertNear(expected.first + expected.second, ad.endMs)
        }
        val transcriptAt = 35 * 60_000L
        assertNear(transcriptAt + 135_000L, result.map.toAudio(transcriptAt))
        assertTrue(log.lines.any { it.contains("sync: break at") })
    }

    @Test
    fun audioThatNeverMatchesFails() = runTest {
        val result = align(Audio(emptyList(), noise = true))

        assertTrue(result is Alignment.Failed)
        assertTrue(log.lines.any { it.contains("sync failed: none of") })
    }

    @Test
    fun timeMapMovesSegmentsAndPlacesAdsBeforeTheNextOne() {
        val map =
            TimeMap(
                listOf(TimeMap.Piece(0, 60_000), TimeMap.Piece(100_000, 90_000)),
                listOf(AdSpan(0, 60_000), AdSpan(160_000, 190_000)),
            )
        val segments = listOf(
            TranscriptSegment(0, 0, 5_000, listOf(TranscriptWord(0, "hi", 0, 0), TranscriptWord(1, "there", 2_000, 0))),
            TranscriptSegment(
                1,
                99_000,
                101_000,
                listOf(TranscriptWord(2, "split", 99_000, 1), TranscriptWord(3, "here", 100_500, 1)),
            ),
            TranscriptSegment(2, 102_000, 104_000, listOf(TranscriptWord(4, "after", 102_000, 2))),
        )
        val mapped = map.apply(segments)

        assertEquals(listOf(60_000L, 159_000L, 192_000L), mapped.map { it.startMs })
        assertEquals(
            listOf(60_000L, 62_000L, 159_000L, 190_500L, 192_000L),
            mapped.flatMap {
                it.words
            }.map { it.startMs },
        )
        assertEquals(mapOf(0 to AdSpan(0, 60_000), 2 to AdSpan(160_000, 190_000)), map.adsBefore(mapped))
        assertEquals(segments, TimeMap.IDENTITY.apply(segments))
        assertTrue(TimeMap.IDENTITY.isIdentity)
    }

    @Test
    fun matchNeedsEnoughAnchors() {
        val aligner = TranscriptAligner(transcript, transcriptMs, { _, _ -> emptyList() }, log)
        val heard = (100 until 110).map { TimedWord("word$it", it * spacing + 5_000) }

        val match = aligner.match(heard)!!
        assertEquals(5_000L, match.offsetMs)
        assertEquals(heard.first().startMs, match.firstAudioMs)
        assertEquals(null, aligner.match(heard.take(4)))
    }

    /** [inner], except that in [fromMs]..[toMs] the audio speaks [words] instead (an ad reading the transcript's text). */
    private class Override(
        private val inner: AudioSampler,
        private val fromMs: Long,
        private val toMs: Long,
        private val words: (Long) -> TimedWord?,
    ) : AudioSampler {
        override suspend fun words(fromMs: Long, durationMs: Long): List<TimedWord> =
            inner.words(fromMs, durationMs).mapNotNull { w ->
                if (w.startMs in
                    this.fromMs until toMs
                ) {
                    words(w.startMs)
                } else {
                    w
                }
            }
    }

    @Test
    fun noRecognizerIsNotReportedAsAMismatch() = runTest {
        val unavailable = TranscriptionException(TranscriptionError.RecognizerUnavailable("Basic: unavailable"), "none")
        val sampler = object : AudioSampler {
            override suspend fun words(fromMs: Long, durationMs: Long): List<TimedWord> = throw unavailable
        }
        val thrown = runCatching { TranscriptAligner(transcript, transcriptMs, sampler, log).align() }.exceptionOrNull()
        assertEquals(unavailable, thrown)
    }

    @Test
    fun aPreRollReadingLaterTranscriptTextIsRejected() = runTest {
        val audio = Audio(listOf(0L to 65_000L))
        val later = 30 * 60_000L
        val sampler =
            Override(audio, 0, 65_000) { t ->
                transcript.getOrNull(((later + t) / spacing).toInt())?.let { TimedWord(it.text, t) }
            }
        val result = TranscriptAligner(transcript, audio.durationMs, sampler, log).align() as Alignment.Aligned

        assertTrue(log.lines.toString(), log.lines.any { it.contains("rejected sample at 0:00 (negative offset") })
        assertNear(65_000L, result.map.toAudio(0))
        assertEquals(1, result.map.ads.size)
        assertNear(0, result.map.ads.single().startMs, 3_000)
        assertNear(65_000, result.map.ads.single().endMs, 3_000)
    }

    @Test
    fun aWeaklyAnchoredOutlierDoesntOverrideItsNeighbours() = runTest {
        val audio = Audio(emptyList())
        val mid = audio.durationMs / 2
        val sampler = Override(audio, mid, mid + TranscriptAligner.SAMPLE_MS) { t ->
            val k = (t - mid) / spacing
            if (k < 6) transcript[((mid - 300_000L) / spacing + k).toInt()].let { TimedWord(it.text, t) } else null
        }
        val result = TranscriptAligner(transcript, audio.durationMs, sampler, log).align() as Alignment.Aligned

        assertTrue(log.lines.toString(), log.lines.any { it.contains("rejected sample at 20:00 (offset +300.0 s") })
        assertTrue("${result.map}", result.map.isIdentity)
    }

    @Test
    fun impossibleMapsAreNeverApplied() {
        val device = TimeMap(listOf(TimeMap.Piece(0, -1_790_500), TimeMap.Piece(100_000, 65_200)))
        assertEquals("a negative offset (-1790500 ms)", device.problem(2_900_000, 3_000_000))
        val decreasing = TimeMap(listOf(TimeMap.Piece(0, 130_000), TimeMap.Piece(600_000, 65_000)))
        assertEquals("offsets that decrease", decreasing.problem(2_900_000, 3_100_000))
        val tooLong = TimeMap(listOf(TimeMap.Piece(0, 400_000)), listOf(AdSpan(0, 400_000)))
        assertEquals("an end after the audio", tooLong.problem(2_900_000, 3_000_000))
        val badAd = TimeMap(listOf(TimeMap.Piece(0, 60_000)), listOf(AdSpan(-5_000, 55_000)))
        assertEquals("an ad outside the audio", badAd.problem(2_900_000, 3_000_000))
        val good = TimeMap(listOf(TimeMap.Piece(0, 65_200), TimeMap.Piece(700_000, 130_300)), listOf(AdSpan(0, 65_200)))
        assertEquals(null, good.problem(2_900_000, 3_100_000))
        assertEquals(null, TimeMap(listOf(TimeMap.Piece(0, -1_000))).problem(2_900_000, 0))
    }

    @Test
    fun thePlaybackPositionIsSampledFirst() = runTest {
        val audio = Audio(listOf(0L to 60_000L))
        TranscriptAligner(transcript, audio.durationMs, audio, log, firstAtMs = 25 * 60_000L).align()
        assertTrue(log.lines.toString(), log.lines.first().startsWith("I   sync sample 25:00–25:15"))
    }
}
