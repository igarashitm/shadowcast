package io.github.igarashitm.shadowcast.speaker

import io.github.igarashitm.shadowcast.benchmark.Fixture
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerTrackerTest {
    private val random = Random(7)

    /** A fixed random direction per voice, plus noise: what a real embedding model roughly gives. */
    private val voices = HashMap<String, FloatArray>()

    private fun voice(name: String, noise: Float = 0.6f): FloatArray {
        val base = voices.getOrPut(name) { FloatArray(DIM) { random.nextFloat() * 2 - 1 } }
        return FloatArray(DIM) { base[it] + (random.nextFloat() * 2 - 1) * noise }
    }

    @Test
    fun twoVoicesGetTwoSpeakersInOrderOfAppearance() {
        val tracker = SpeakerTracker()
        val order = listOf("linda", "linda", "sam", "linda", "sam", "sam", "linda")
        val labels = order.map { tracker.assign(voice(it), 3_000).speaker }

        assertEquals(listOf(1, 1, 2, 1, 2, 2, 1), labels)
        assertEquals(2, tracker.count)
    }

    @Test
    fun oneVoiceStaysOneSpeaker() {
        val tracker = SpeakerTracker()
        val labels = (1..30).map { tracker.assign(voice("solo"), 2_500).speaker }
        assertEquals(List(30) { 1 }, labels)
    }

    @Test
    fun shortPhrasesAndMissingEmbeddingsContinueThePreviousSpeaker() {
        val tracker = SpeakerTracker()
        assertNull(tracker.assign(voice("a"), 400).speaker)
        assertEquals(1, tracker.assign(voice("a"), 3_000).speaker)
        assertEquals(2, tracker.assign(voice("b"), 3_000).speaker)
        val short = tracker.assign(voice("a"), 500)
        assertEquals(2, short.speaker)
        assertNull(short.similarity)
        assertEquals(2, tracker.assign(null, 3_000).speaker)
        assertEquals(2, tracker.count)
    }

    @Test
    fun centroidsAreKnownForSpeakersWithPhrases() {
        val tracker = SpeakerTracker()
        tracker.assign(voice("linda"), 3_000)
        tracker.assign(voice("linda"), 3_000)
        assertEquals(2, tracker.centroid(1)?.second)
        assertNull(tracker.centroid(2))
        assertNull(SpeakerTracker().centroid(1))
    }

    @Test
    fun snapshotRestoresSpeakersForAResumedTranscription() {
        val tracker = SpeakerTracker()
        repeat(3) { tracker.assign(voice("linda"), 3_000) }
        repeat(3) { tracker.assign(voice("sam"), 3_000) }

        val resumed = SpeakerTracker().apply { restore(tracker.snapshot()) }
        assertEquals(2, resumed.count)
        assertEquals(1, resumed.assign(voice("linda"), 3_000).speaker)
        assertEquals(2, resumed.assign(voice("sam"), 3_000).speaker)
        assertEquals(2, resumed.assign(null, 3_000).speaker)
    }

    @Test
    fun labels() {
        assertEquals("Speaker 3", SpeakerTracker.label(3))
    }

    /** The test podcast's real speaker turns, with synthetic voices: checks the ≥ 90 % plumbing. */
    @Test
    fun testPodcastTurnsAreLabelledConsistently() {
        Fixture.assumePresent()
        val truth = Fixture.truth
        val tracker = SpeakerTracker()
        val labels = truth.sentences.map { s -> tracker.assign(voice(s.speaker), s.endMs - s.startMs).speaker }
        val mapping = labels.zip(truth.sentences).groupBy({ it.first }, { it.second.speaker })
            .mapValues { (_, names) -> names.groupingBy { it }.eachCount().maxBy { it.value }.key }
        val right = labels.zip(truth.sentences).count { (label, s) -> mapping[label] == s.speaker }
        assertTrue("$right of ${truth.sentences.size}", right >= truth.sentences.size * 0.9)
    }

    private companion object {
        const val DIM = 64
    }
}
