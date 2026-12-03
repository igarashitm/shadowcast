package io.github.igarashitm.shadowcast.speaker

import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerFinalTest {
    private val dim = 64
    private val random = Random(7)

    private fun unit() = SpeakerClustering.normalized(FloatArray(dim) { random.nextFloat() * 2 - 1 })

    private val channel = unit()

    private fun voice(): FloatArray = unit().let { own ->
        SpeakerClustering.normalized(
            FloatArray(dim) {
                own[it] +
                    channel[it]
            },
        )
    }

    private fun phrase(of: FloatArray) = unit().let { n ->
        SpeakerClustering.normalized(
            FloatArray(dim) {
                of[it] +
                    0.35f * n[it]
            },
        )
    }

    private val a = voice()
    private val b = voice()

    /** Eight turns of three 4 s phrases, A first; all shown as "Speaker 1", as the online tracker left them. */
    private val phrases = (0 until 24).map { i ->
        PhraseVoice(i, i * 4_500L, i * 4_500L + 4_000, phrase(if ((i / 3) % 2 == 0) a else b))
    }
    private val segments = phrases.map {
        TranscriptSegment(it.segmentIndex, it.startMs, it.endMs, emptyList(), speaker = "Speaker 1")
    }

    @Test
    fun theFinalPassSplitsWhatTheOnlineTrackerMerged() {
        val result = SpeakerFinal.compute(phrases, segments, EpisodeSpeakers())
        assertEquals(2, result.clusters)
        assertEquals((3 until 24).filter { (it / 3) % 2 == 1 }.associateWith { "Speaker 2" }, result.relabelled)
        assertTrue(result.learned.isEmpty())
    }

    @Test
    fun aUserNameStaysOnItsVoiceAndIsLearned() {
        val named = segments.map { it.copy(speaker = "Linda") }
        val result = SpeakerFinal.compute(phrases, named, EpisodeSpeakers().named("Speaker 1", "Linda"))
        assertEquals("Linda", result.speakers.names["Speaker 1"])
        assertFalse(result.speakers.isAuto("Speaker 1"))
        assertEquals(setOf("Speaker 2"), result.relabelled.values.toSet())
        assertEquals(12, result.learned.getValue("Linda").size)
    }

    @Test
    fun publisherSpeakersNameTheVoicesAndTeachThePodcast() {
        val publisher = (0 until 8).map { turn ->
            TranscriptSegment(
                turn,
                turn * 13_500L,
                turn * 13_500L + 13_400,
                emptyList(),
                speaker = if (turn % 2 ==
                    0
                ) {
                    "Jerod"
                } else {
                    "Adam"
                },
            )
        }
        val result = SpeakerFinal.compute(phrases, segments, EpisodeSpeakers(), publisher)
        assertEquals(mapOf("Speaker 1" to "Jerod", "Speaker 2" to "Adam"), result.speakers.names)
        assertTrue(result.speakers.isAuto("Speaker 2"))
        assertEquals("Jerod", result.relabelled[0])
        assertEquals("Adam", result.relabelled[3])
        assertEquals(setOf("Jerod", "Adam"), result.learned.keys)
    }

    @Test
    fun rememberedVoicesNameTheNextEpisodeUnlessRejected() {
        val voices = PodcastVoices().learn(
            "ep1",
            mapOf(
                "Sam" to List(10) { phrase(b) },
                "Linda" to List(10) { phrase(a) },
            ),
        )
        val result = SpeakerFinal.compute(phrases, segments, EpisodeSpeakers(), voices = voices)
        assertEquals(mapOf("Speaker 1" to "Linda", "Speaker 2" to "Sam"), result.speakers.names)
        assertEquals(EpisodeSpeakers.SOURCE_VOICE, result.speakers.auto["Speaker 2"])
        assertTrue("voice matches don't teach the podcast", result.learned.isEmpty())

        val rejected = EpisodeSpeakers().rejectedName("Speaker 2", "Sam")
        val again = SpeakerFinal.compute(phrases, segments, rejected, voices = voices)
        assertNull(again.speakers.names["Speaker 2"])
        assertEquals("Speaker 2", again.relabelled[3])
    }

    private val hosts = listOf(
        IntroNames.Candidate("Alex Example", host = true, fromFeed = true),
        IntroNames.Candidate("Robin Sample", host = true, fromFeed = true),
    )

    /** [segments] with [lines] as the words of the first phrases. */
    private fun saying(vararg lines: String) = segments.map { s ->
        val text = lines.getOrNull(s.index) ?: "Words."
        s.copy(words = text.split(" ").mapIndexed { i, w -> TranscriptWord(i, w, s.startMs, s.index) })
    }

    @Test
    fun introductionsNameTheSpeakersAndTeachThePodcast() {
        val said = saying("I'm Alex, and with me as always is Robin.")
        val result = SpeakerFinal.compute(phrases, said, EpisodeSpeakers(), candidates = hosts)
        assertEquals(mapOf("Speaker 1" to "Alex Example", "Speaker 2" to "Robin Sample"), result.speakers.names)
        assertEquals(EpisodeSpeakers.SOURCE_INTRO, result.speakers.auto["Speaker 2"])
        assertEquals(setOf("Alex Example", "Robin Sample"), result.learned.keys)
        assertEquals(listOf("I'm", "with me is"), result.introFindings.map { it.pattern })
        assertNull(result.eliminated)
    }

    @Test
    fun theLastSpeakerIsNamedByElimination() {
        val result = SpeakerFinal.compute(phrases, saying("Hi, I'm Robin."), EpisodeSpeakers(), candidates = hosts)
        assertEquals(mapOf("Speaker 1" to "Robin Sample", "Speaker 2" to "Alex Example"), result.speakers.names)
        assertEquals(EpisodeSpeakers.SOURCE_ELIMINATION, result.speakers.auto["Speaker 2"])
        assertEquals("Speaker 2", result.eliminated)
        assertEquals(setOf("Robin Sample", "Alex Example"), result.learned.keys)
    }

    @Test
    fun introductionsNeverOverruleTheUserOrARejection() {
        val said = saying("I'm Alex, and with me as always is Robin.")
        val speakers = EpisodeSpeakers().named("Speaker 1", "Linda").rejectedName("Speaker 2", "Robin Sample")
        val result = SpeakerFinal.compute(phrases, said, speakers, candidates = hosts)
        assertEquals(mapOf("Speaker 1" to "Linda"), result.speakers.names)
    }

    @Test
    fun anIntroductionMatchingOnlyAKnownVoiceDoesNotTeachIt() {
        val known = listOf(IntroNames.Candidate("Robin", host = true, fromFeed = false))
        val result = SpeakerFinal.compute(phrases, saying("I'm Robin."), EpisodeSpeakers(), candidates = known)
        assertEquals(mapOf("Speaker 1" to "Robin"), result.speakers.names)
        assertEquals(EpisodeSpeakers.SOURCE_INTRO_KNOWN, result.speakers.auto["Speaker 1"])
        assertTrue(result.learned.isEmpty())
        assertFalse(EpisodeSpeakers.teaches(EpisodeSpeakers.SOURCE_INTRO_KNOWN))
        assertTrue(EpisodeSpeakers.teaches(null))
    }

    @Test
    fun theModelNamesWhatTheRulesLeftAndOnlyFeedMatchesTeach() {
        val first = SpeakerFinal.compute(phrases, saying("Hello."), EpisodeSpeakers(), candidates = emptyList())
        assertEquals(setOf("Speaker 1", "Speaker 2"), first.unnamed)
        assertEquals(phrases.size, first.opening.size)

        val answers = mapOf(
            "Speaker 1" to IntroPrompt.Answer("Alex Example", hosts[0], sure = false),
            "Speaker 2" to IntroPrompt.Answer("Jordan", null, sure = true),
        )
        val result = SpeakerFinal.compute(phrases, saying("Hello."), EpisodeSpeakers(), modelNames = answers)
        assertEquals(mapOf("Speaker 1" to "Alex Example", "Speaker 2" to "Jordan"), result.speakers.names)
        assertEquals(EpisodeSpeakers.SOURCE_MODEL, result.speakers.auto["Speaker 1"])
        assertEquals(EpisodeSpeakers.SOURCE_MODEL_GUESS, result.speakers.auto["Speaker 2"])
        assertEquals(setOf("Alex Example"), result.learned.keys)
        assertTrue(result.unnamed.isEmpty())
    }

    @Test
    fun correctionsOfAutomaticNamesAreKeptForTheReport() {
        val auto = EpisodeSpeakers()
            .autoNamed("Speaker 1", "Alex Example", EpisodeSpeakers.SOURCE_INTRO)
            .autoNamed("Speaker 2", "Robin Sample", EpisodeSpeakers.SOURCE_ELIMINATION)
            .autoNamed("Speaker 3", "Casey", EpisodeSpeakers.SOURCE_VOICE)
        val fixed = auto.named("Speaker 1", "Alex Example").rejectedName("Speaker 2", "Robin Sample")
            .named("Speaker 3", "Jordan").named("Speaker 4", "Sam")
        assertEquals(
            mapOf("Speaker 2" to EpisodeSpeakers.SOURCE_ELIMINATION, "Speaker 3" to EpisodeSpeakers.SOURCE_VOICE),
            fixed.corrected,
        )
        assertEquals(fixed, EpisodeSpeakers.decode(fixed.encode()))
        val again = SpeakerFinal.compute(phrases, segments, fixed)
        assertEquals(fixed.corrected, again.speakers.corrected)

        val report = SpeakerReport.naming(
            "The Show",
            listOf(
                SpeakerReport.NamingEntry("One", setOf("Speaker 1", "Speaker 2", "Speaker 3"), fixed),
                SpeakerReport.NamingEntry("Two", setOf("Speaker 1"), auto),
            ),
        )
        assertEquals(
            """
            Naming for "The Show": 2 episodes with speaker labels
              One: Speaker 1 Alex Example (user), Speaker 2 unnamed, Speaker 3 Jordan (user); corrected: Speaker 2 (elimination), Speaker 3 (voice)
              Two: Speaker 1 Alex Example (intro)
            Named 3 of 4 labels: intro 1, user 2
            Episodes with every label named: 1 of 2
            Automatic names the user corrected: elimination 1, voice 1
            """.trimIndent(),
            report,
        )
    }

    @Test
    fun namesAndVoicesSurviveTheirFiles() {
        val speakers = EpisodeSpeakers().named(
            "Speaker 1",
            "Linda",
        ).autoNamed("Speaker 2", "Sam", EpisodeSpeakers.SOURCE_VOICE)
            .rejectedName("Speaker 3", "Sam")
        assertEquals(speakers, EpisodeSpeakers.decode(speakers.encode()))
        assertEquals(EpisodeSpeakers(), EpisodeSpeakers.decode("{oops"))
        assertEquals(EpisodeSpeakers(), EpisodeSpeakers.decode(null))
        assertEquals("Speaker 1", speakers.labelOf("Linda"))
        assertEquals("Speaker 4", speakers.labelOf("Speaker 4"))
        assertEquals("Speaker 4", speakers.shown("Speaker 4"))
        assertEquals(emptySet<String>(), speakers.named("Speaker 3", "Sam").rejected["Speaker 3"])

        val lines = listOf(
            EpisodeSpeakers.encodeVoice(PhraseVoice(0, 0, 900, null)),
            EpisodeSpeakers.encodeVoice(phrases[1]),
            "garbage",
            "x\t1\t2\t-",
            EpisodeSpeakers.encodeVoice(PhraseVoice(0, 0, 900, phrases[0].embedding)),
            EpisodeSpeakers.encodeVoice(PhraseVoice(1, 4_500, 8_500, null)),
        )
        val decoded = EpisodeSpeakers.decodeVoices(lines.asSequence())
        assertEquals(listOf(0, 1), decoded.map { it.segmentIndex })
        assertTrue("a deferred embedding fills the phrase in", decoded[0].embedding != null)
        assertTrue("a later line without one keeps it", decoded[1].embedding != null)
        assertEquals(3, SpeakerFinal.number("Speaker 3"))
        assertNull(SpeakerFinal.number("Linda"))
        assertNull(SpeakerFinal.number("Speaker 3b"))
    }

    @Test
    fun recurringHostsAreNamedWhileTranscribing() {
        val voices = PodcastVoices().learn("ep1", mapOf("Linda" to List(10) { phrase(a) }))
        val centroid = requireNotNull(SpeakerClustering.centroid(List(4) { phrase(a) }))
        assertEquals("Linda", SpeakerFinal.liveName("Speaker 1", centroid, 4, EpisodeSpeakers(), voices))
        assertNull(SpeakerFinal.liveName("Speaker 1", centroid, 2, EpisodeSpeakers(), voices))
        assertNull(SpeakerFinal.liveName("Speaker 1", centroid, 4, EpisodeSpeakers().named("Speaker 1", "Sam"), voices))
        assertNull(
            SpeakerFinal.liveName("Speaker 2", centroid, 4, EpisodeSpeakers().named("Speaker 1", "Linda"), voices),
        )
        assertNull(
            SpeakerFinal.liveName(
                "Speaker 1",
                centroid,
                4,
                EpisodeSpeakers().rejectedName("Speaker 1", "Linda"),
                voices,
            ),
        )
    }

    @Test
    fun aRenameTeachesTheVoicesShowingThatName() {
        val shown = segments.mapIndexed { i, s -> s.copy(speaker = if ((i / 3) % 2 == 0) "Linda" else "Speaker 2") }
        val speakers = EpisodeSpeakers().named(
            "Speaker 1",
            "Linda",
        ).autoNamed("Speaker 3", "Sam", EpisodeSpeakers.SOURCE_VOICE)
        val learned = SpeakerFinal.learnedFrom(phrases, shown, speakers)
        assertEquals(setOf("Linda"), learned.keys)
        assertEquals(12, learned.getValue("Linda").size)
    }

    @Test
    fun windowsAreCutFromTheStream() {
        val collector = WindowCollector(1_000, listOf(1_250L to 1_260L, 1_000L to 1_010L, 2_000L to 2_005L))
        val audio = ShortArray(16 * 1_000) { it.toShort() }
        val first = collector.feed(audio.copyOfRange(0, 4_100))
        assertEquals(listOf(1_000L to 1_010L), first.map { it.first })
        assertEquals((0 until 160).map { it.toShort() }, first[0].second.toList())
        val second = collector.feed(audio.copyOfRange(4_100, 16 * 1_000))
        assertEquals(listOf(1_250L to 1_260L), second.map { it.first })
        assertEquals(4_000.toShort(), second[0].second.first())
        assertEquals(4_159.toShort(), second[0].second.last())
        assertFalse(collector.done)
        val third = collector.feed(ShortArray(16 * 10) { 7 })
        assertEquals(listOf(2_000L to 2_005L), third.map { it.first })
        assertTrue(collector.done)
    }

    @Test
    fun theSpeakerReportScoresAndSweeps() {
        val truth = phrases.map { if ((it.segmentIndex / 3) % 2 == 0) "Jerod" else "Adam" }
        val text = SpeakerReport.format("The Changelog", phrases, truth, SpeakerReport.Load(24, 4_800, 96_000))
        assertTrue(
            text,
            text.startsWith("Speaker report for \"The Changelog\": 24 phrases, 24 with a publisher speaker"),
        )
        assertTrue(text, text.contains("Embedding: 24 phrases in 4800 ms, 200 ms per phrase, RTF 0.05"))
        assertTrue(
            text,
            text.contains(
                "Final pass (threshold 0.60, raw, min phrase 1000 ms, min share 5%): purity 100%, coverage 100%",
            ),
        )
        assertTrue(text, text.contains("Online at 0.45 (#36): purity 50%"))
        assertTrue(text, text.contains("Sweep, best first:"))
        assertTrue(text, text.contains("\nBest: threshold"))
        val none = SpeakerReport.format("X", phrases, List(phrases.size) { null }, SpeakerReport.Load(0, 0, 0))
        assertTrue(none, none.endsWith("this episode can't be scored."))
    }

    @Test
    fun embeddingsUseTheMiddleOfLongPhrases() {
        val samples = ShortArray(16 * 10_000) { (it / 16).toShort() }
        val middle = EmbeddingWindow.middle(samples)
        assertEquals(16 * 3_000, middle.size)
        assertEquals(3_500.toShort(), middle.first())
        val short = ShortArray(100)
        assertTrue(EmbeddingWindow.middle(short) === short)
        assertEquals(13_500L to 16_500L, EmbeddingWindow.middle(10_000, 20_000))
        assertEquals(0L to 2_000L, EmbeddingWindow.middle(0, 2_000))
    }

    @Test
    fun theReportSummarizesSimilaritiesByPublisherSpeaker() {
        val truth = phrases.map { if ((it.segmentIndex / 3) % 2 == 0) "Jerod" else "Adam" }
        val (same, different, all) = SpeakerReport.similarities(phrases, truth, centered = false)
        assertTrue("$same vs $different", same.mean > different.mean + 0.2f)
        assertEquals(24 * 23 / 2, all.pairs)
        assertEquals(same.pairs + different.pairs, all.pairs)
        val centered = SpeakerReport.similarities(phrases, truth, centered = true)
        assertTrue("centering pushes different voices apart", centered.second.mean < different.mean)
        assertEquals("none", SpeakerReport.Spread(0, 0f, 0f, 0f).toString())

        val unscored = SpeakerReport.format(
            "X",
            phrases,
            List(phrases.size) {
                null
            },
            SpeakerReport.Load(24, 100, 96_000, 2, 300, 0.97),
        )
        assertTrue(
            unscored,
            unscored.contains(
                "Whole phrases (first 2 long ones): 150 ms per phrase; window vs whole embedding cosine 0.97",
            ),
        )
        assertTrue(unscored, unscored.contains("Clusters by threshold (raw): 0.30→"))
        assertTrue(unscored, unscored.contains("Similarities centered: same speaker none"))
    }
}
