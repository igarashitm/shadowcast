package io.github.igarashitm.shadowcast.speaker

import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerClusteringTest {
    private val dim = 64
    private val random = Random(41)

    private fun unit(): FloatArray = SpeakerClustering.normalized(FloatArray(dim) { random.nextFloat() * 2 - 1 })

    private val channel = unit()

    /** A voice in a recording all voices share: the channel component makes different voices about 0.5 alike. */
    private fun voice(): FloatArray {
        val own = unit()
        return SpeakerClustering.normalized(FloatArray(dim) { own[it] + channel[it] })
    }

    private fun phrase(of: FloatArray, noise: Float = 0.35f): FloatArray {
        val n = unit()
        return SpeakerClustering.normalized(FloatArray(dim) { of[it] + noise * n[it] })
    }

    /** An interview: [turns] alternating turns of 3 phrases of 4 s, starting with A. */
    private fun interview(a: FloatArray, b: FloatArray, turns: Int = 20): Pair<List<PhraseVoice>, List<String>> {
        val phrases = mutableListOf<PhraseVoice>()
        val truth = mutableListOf<String>()
        var t = 0L
        for (turn in 0 until turns) {
            repeat(3) {
                val who = if (turn % 2 == 0) a else b
                phrases += PhraseVoice(phrases.size, t, t + 4_000, phrase(who))
                truth += if (turn % 2 == 0) "A" else "B"
                t += 4_500
            }
        }
        return phrases to truth
    }

    @Test
    fun twoVoicesOnOneMicrophoneCollapseOnlineButSeparateInTheFinalPass() {
        val a = voice()
        val b = voice()
        val (phrases, truth) = interview(a, b)
        val crossSimilarity = SpeakerClustering.dot(a, b)
        assertTrue("voices share the channel: $crossSimilarity", crossSimilarity in 0.4f..0.7f)

        val online = SpeakerScore.online(phrases, truth, threshold = 0.45f)
        assertEquals("the online tracker at #36's 0.45 merges both voices, as on the device", 1, online.found)

        val clusters = SpeakerClustering.cluster(phrases)
        val result = SpeakerScore.score(phrases, clusters, truth)
        assertEquals(2, result.found)
        assertEquals(1.0, result.purity, 1e-9)
        assertEquals(1.0, result.coverage, 1e-9)
        assertEquals(0, clusters.first())
    }

    @Test
    fun shortPhrasesAndMissingEmbeddingsJoinANeighbour() {
        val a = voice()
        val b = voice()
        val phrases = listOf(
            PhraseVoice(0, 0, 500, null),
            PhraseVoice(1, 500, 4_500, phrase(a)),
            PhraseVoice(2, 4_500, 8_500, phrase(a)),
            PhraseVoice(3, 8_500, 9_000, phrase(b)),
            PhraseVoice(4, 9_000, 13_000, phrase(b)),
            PhraseVoice(5, 13_000, 17_000, phrase(b)),
            PhraseVoice(6, 17_000, 18_000, null),
        )
        assertArrayEquals(
            intArrayOf(0, 0, 0, 1, 1, 1, 1),
            SpeakerClustering.cluster(phrases, ClusterSettings(minShare = 0.0)),
        )
        assertArrayEquals(IntArray(2) { -1 }, SpeakerClustering.cluster(listOf(phrases[0], phrases[6])))
    }

    @Test
    fun aBriefOddVoiceFoldsIntoItsNearestSpeaker() {
        val a = voice()
        val b = voice()
        val (phrases, _) = interview(a, b, turns = 10)
        val odd = phrases + PhraseVoice(phrases.size, 200_000, 202_000, voice())
        val clusters = SpeakerClustering.cluster(odd, ClusterSettings(minShare = 0.05))
        assertEquals(2, clusters.toSet().size)
        assertEquals(3, SpeakerClustering.cluster(odd, ClusterSettings(minShare = 0.0)).toSet().size)
    }

    @Test
    fun centeringRemovesWhatAllVoicesShare() {
        val a = voice()
        val b = voice()
        val (phrases, _) = interview(a, b, turns = 4)
        val raw = SpeakerClustering.units(phrases, centered = false)
        val centered = SpeakerClustering.units(phrases, centered = true)
        val crossRaw = SpeakerClustering.dot(requireNotNull(raw[0]), requireNotNull(raw[3]))
        val crossCentered = SpeakerClustering.dot(requireNotNull(centered[0]), requireNotNull(centered[3]))
        assertTrue("$crossCentered < $crossRaw", crossCentered < crossRaw - 0.3f)
        assertNull(SpeakerClustering.centroid(emptyList()))
    }

    @Test
    fun theSweepFindsSettingsThatSeparateTheHosts() {
        val (phrases, truth) = interview(voice(), voice())
        val rows = SpeakerScore.sweep(
            phrases,
            truth,
            thresholds = listOf(0.3f, 0.6f, 0.9f),
            minShares = listOf(0.05),
            minPhrases = listOf(1_000),
        )
        assertEquals(6, rows.size)
        assertEquals(1.0, rows.first().result.f, 1e-9)
        assertTrue(rows.last().result.f < 1.0)
        val text = SpeakerScore.format(rows.first().result)
        assertTrue(text, text.startsWith("purity 100%, coverage 100%, F 1.00, 2 clusters for 2 speakers"))
        assertTrue(text, text.contains("cluster 1: A 120 s"))
    }

    @Test
    fun publisherSpeakersMarkTheTruthAndNameLabels() {
        val (phrases, _) = interview(voice(), voice(), turns = 4)
        val publisher = listOf(
            TranscriptSegment(0, 0, 13_400, emptyList(), speaker = "Jerod"),
            TranscriptSegment(1, 13_500, 26_900, emptyList(), speaker = "Adam"),
            TranscriptSegment(2, 27_000, 40_400, emptyList(), speaker = "Jerod"),
            TranscriptSegment(3, 40_500, 53_900, emptyList(), speaker = "Adam"),
        )
        val truth = SpeakerScore.truthFor(phrases, publisher)
        assertEquals(listOf("Jerod", "Jerod", "Jerod", "Adam", "Adam", "Adam"), truth.take(6))
        val labels = SpeakerNames.stableLabels(phrases, SpeakerClustering.cluster(phrases), List(phrases.size) { null })
        assertEquals(mapOf(1 to "Jerod", 2 to "Adam"), SpeakerNames.fromPublisher(phrases, labels, publisher))
        assertEquals(emptyMap<Int, String>(), SpeakerNames.fromPublisher(phrases, labels, emptyList()))
    }

    @Test
    fun finalLabelsKeepTheNumbersAlreadyShown() {
        val phrases = (0 until 6).map { PhraseVoice(it, it * 1_000L, it * 1_000L + 900, null) }
        val clusters = intArrayOf(0, 0, 1, 1, 2, 2)
        val shown = listOf(2, 2, 1, 1, 1, null)
        assertArrayEquals(intArrayOf(2, 2, 1, 1, 3, 3), SpeakerNames.stableLabels(phrases, clusters, shown))
        assertArrayEquals(intArrayOf(1, 1, 2, 2, 3, 3), SpeakerNames.stableLabels(phrases, clusters, List(6) { null }))
    }

    @Test
    fun recurringHostsAreRecognizedAndCanBeRejected() {
        val linda = voice()
        val sam = voice()
        val voices = PodcastVoices()
            .learn("ep1", mapOf("Linda" to List(8) { phrase(linda) }, "Sam" to List(8) { phrase(sam) }))
            .learn("ep2", mapOf("Sam" to List(4) { phrase(sam) }))
            .learn("ep2", mapOf("Sam" to List(4) { phrase(sam) }))
        assertEquals("learning an episode again replaces it", 12, voices.voices.first { it.name == "Sam" }.phrases)
        assertEquals(8, voices.learn("ep2", emptyMap()).voices.first { it.name == "Sam" }.phrases)
        assertEquals(
            listOf("Sam"),
            PodcastVoices().learn(
                "ep1",
                mapOf("Sam" to listOf(phrase(sam))),
            ).learn("ep1", emptyMap()).learn("ep2", mapOf("Sam" to listOf(phrase(sam)))).voices.map {
                it.name
            },
        )
        assertTrue(
            PodcastVoices().learn("ep1", mapOf("Sam" to listOf(phrase(sam)))).learn("ep1", emptyMap()).voices.isEmpty(),
        )

        val episode = mapOf(
            1 to
                SpeakerClustering.normalized(
                    FloatArray(dim) { i ->
                        (0 until 6).sumOf { phrase(sam)[i].toDouble() }.toFloat()
                    },
                ),
            2 to
                SpeakerClustering.normalized(
                    FloatArray(dim) { i ->
                        (0 until 6).sumOf { phrase(linda)[i].toDouble() }.toFloat()
                    },
                ),
            3 to voice(),
        )
        assertEquals(mapOf(1 to "Sam", 2 to "Linda"), voices.names(episode))
        assertEquals(mapOf(2 to "Linda"), voices.names(episode, rejected = mapOf(1 to setOf("Sam"))))

        val decoded = PodcastVoices.decode(voices.encode())
        assertEquals(listOf("Linda", "Sam"), decoded.voices.map { it.name })
        assertArrayEquals(voices.voices[0].centroid, decoded.voices[0].centroid, 1e-6f)
        assertEquals(12, decoded.voices[1].phrases)
        assertEquals(listOf("Linda"), decoded.forget("Sam").voices.map { it.name })
        assertTrue(PodcastVoices.decode("not json").voices.isEmpty())
        assertTrue(PodcastVoices.decode(null).voices.isEmpty())
    }

    @Test
    fun embeddingsAreDeferredWhileTheyWouldPushTranscriptionBehind() {
        val pacer = EmbeddingPacer(window = 3, maxFactor = 0.8, resumeFactor = 0.6)
        repeat(3) { pacer.record(5_000, 1_000, 500, embedded = true) }
        assertTrue(pacer.embedNow())
        repeat(3) { pacer.record(5_000, 1_000, 4_000, embedded = true) }
        assertTrue(!pacer.embedNow())
        pacer.record(5_000, 1_000, 0, embedded = false)
        assertTrue("recognition alone plus the last embedding cost is still too much", !pacer.embedNow())
        pacer.record(0, 0, 0, embedded = false)
        assertEquals(1, pacer.deferred)
        val calm = EmbeddingPacer(window = 2, maxFactor = 0.8, resumeFactor = 0.6, probeEvery = 3)
        calm.record(10_000, 1_000, 8_000, embedded = true)
        calm.record(10_000, 1_000, 8_000, embedded = true)
        assertTrue(!calm.embedNow())
        repeat(2) { calm.record(10_000, 1_000, 0, embedded = false) }
        assertTrue("every third phrase probes the cost again", calm.embedNow())
        calm.record(10_000, 1_000, 500, embedded = true)
        assertTrue("the load went away", calm.embedNow())
    }
}
