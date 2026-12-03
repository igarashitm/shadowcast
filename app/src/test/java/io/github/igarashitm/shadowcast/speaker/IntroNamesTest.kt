package io.github.igarashitm.shadowcast.speaker

import io.github.igarashitm.shadowcast.feed.FeedPerson
import io.github.igarashitm.shadowcast.speaker.IntroNames.Candidate
import io.github.igarashitm.shadowcast.speaker.IntroNames.Phrase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntroNamesTest {
    private val alex = Candidate("Alex Example", host = true, fromFeed = true)
    private val robin = Candidate("Robin Sample", host = true, fromFeed = true)
    private val casey = Candidate("Casey Guest", host = false, fromFeed = true)
    private val hosts = listOf(alex, robin)

    private fun phrases(vararg lines: Pair<String, String>, stepMs: Long = 5_000) =
        lines.mapIndexed { i, (label, text) -> Phrase(i, i * stepMs, label, text) }

    private fun names(found: Map<String, IntroNames.Finding>) = found.mapValues { it.value.name }

    @Test
    fun selfIntroductionNamesItsOwnLabel() {
        val found = IntroNames.find(phrases("Speaker 1" to "Hi everyone, I'm Alex and welcome to the show."), hosts)
        assertEquals(mapOf("Speaker 1" to "Alex Example"), names(found))
        assertEquals("I'm", found.getValue("Speaker 1").pattern)
    }

    @Test
    fun introducingSomeoneElseNamesTheNextOtherSpeaker() {
        val found = IntroNames.find(
            phrases(
                "Speaker 1" to "I'm Alex, and with me as always is Robin.",
                "Speaker 1" to "Let's get going.",
                "Speaker 2" to "Hello hello.",
            ),
            hosts,
        )
        assertEquals(mapOf("Speaker 1" to "Alex Example", "Speaker 2" to "Robin Sample"), names(found))
    }

    @Test
    fun eachPatternIsRecognized() {
        val cases = listOf(
            "My name is Alex." to "Speaker 1",
            "This is your host, Alex." to "Speaker 1",
            "Hey folks, Alex here." to "Speaker 1",
            "Today I'm joined by my co-host Alex." to "Speaker 2",
            "I'm here with my friend Alex." to "Speaker 2",
            "With me today is Alex." to "Speaker 2",
            "Our guest today is Alex." to "Speaker 2",
        )
        for ((line, label) in cases) {
            val found = IntroNames.find(phrases("Speaker 1" to line, "Speaker 2" to "Thanks."), hosts)
            assertEquals(line, mapOf(label to "Alex Example"), names(found))
        }
    }

    @Test
    fun aNameMustBeACandidate() {
        val found = IntroNames.find(
            phrases("Speaker 1" to "I'm excited. This is Morgan, and I'm Jamie.", "Speaker 2" to "Hi."),
            hosts,
        )
        assertTrue(found.isEmpty())
    }

    @Test
    fun saidNameIsShownInFullOnlyWhenUnambiguous() {
        val two = listOf(alex, Candidate("Alex Other", host = true, fromFeed = true))
        assertEquals("Alex Example" to alex, IntroNames.resolve("Alex and", hosts))
        assertEquals("Alex", IntroNames.resolve("Alex", two)?.first)
        assertEquals("Alex Other", IntroNames.resolve("Alex Other here", two)?.first)
        assertNull(IntroNames.resolve("Sam", hosts))
    }

    @Test
    fun disagreeingFindingsLeaveTheLabelUnnamed() {
        val found = IntroNames.find(
            phrases("Speaker 1" to "I'm Alex.", "Speaker 1" to "Well, I'm Robin, as you know."),
            hosts,
        )
        assertTrue(found.isEmpty())
    }

    @Test
    fun aNameFoundForTwoLabelsGoesToTheOneWithMoreFindings() {
        val found = IntroNames.find(
            phrases(
                "Speaker 1" to "I'm Alex.",
                "Speaker 1" to "Again, I'm Alex.",
                "Speaker 2" to "And I'm Alex too, apparently.",
            ),
            hosts,
        )
        assertEquals(mapOf("Speaker 1" to "Alex Example"), names(found))
    }

    @Test
    fun onlyTheOpeningAndEachLabelsFirstPhrasesCount() {
        val late = phrases(
            "Speaker 1" to "Hello.",
            "Speaker 1" to "Still talking.",
            "Speaker 1" to "More.",
            "Speaker 1" to "And more.",
            "Speaker 1" to "I'm Alex, by the way.",
            "Speaker 2" to "I'm Robin.",
            stepMs = 60_000,
        )
        assertEquals(mapOf("Speaker 2" to "Robin Sample"), names(IntroNames.find(late, hosts)))
    }

    @Test
    fun findingsAreRecordedWithoutTheirText() {
        val findings = mutableListOf<IntroNames.Finding>()
        IntroNames.find(phrases("Speaker 1" to "I'm Alex."), hosts, findings)
        assertEquals(listOf(IntroNames.Finding("Speaker 1", "Alex Example", "I'm", 0, alex)), findings)
    }

    @Test
    fun candidatesComeFromTheFeedDescriptionsAndLearnedVoices() {
        val candidates = IntroNames.candidates(
            showPersons = listOf(FeedPerson("Alex Example")),
            episodePersons = listOf(FeedPerson("Casey Guest", "guest")),
            author = "Alex Example & Robin Sample",
            showDescription = "<p>The Weekly Chat is hosted by Alex Example and Robin Sample. " +
                "Listen on Apple Podcasts.</p>",
            episodeDescription = "This week Jordan Visitor joins The Weekly Chat.",
            learned = listOf("Robin", "Sam"),
            titles = listOf("The Weekly Chat"),
        )
        assertEquals(
            listOf(
                Candidate("Alex Example", host = true, fromFeed = true),
                Candidate("Casey Guest", host = false, fromFeed = true),
                Candidate("Robin Sample", host = true, fromFeed = true),
                Candidate("Jordan Visitor", host = false, fromFeed = true),
                Candidate("Robin", host = true, fromFeed = false),
                Candidate("Sam", host = true, fromFeed = false),
            ),
            candidates,
        )
    }

    @Test
    fun eliminationNamesTheLastLabelAfterTheOneHostLeft() {
        val counts = mapOf("Speaker 1" to 10, "Speaker 2" to 8, "Speaker 3" to 1)
        assertEquals(
            "Speaker 2" to robin,
            IntroNames.eliminate(counts, mapOf("Speaker 1" to "Alex"), hosts + casey),
        )
    }

    @Test
    fun eliminationNeedsOneUnnamedLabelOneHostLeftAndNoRejection() {
        val counts = mapOf("Speaker 1" to 10, "Speaker 2" to 8)
        assertNull(IntroNames.eliminate(counts, emptyMap(), hosts))
        assertNull(IntroNames.eliminate(mapOf("Speaker 1" to 10), emptyMap(), listOf(alex)))
        assertNull(IntroNames.eliminate(counts, mapOf("Speaker 1" to "Casey"), hosts))
        assertNull(
            IntroNames.eliminate(
                counts,
                mapOf("Speaker 1" to "Alex"),
                hosts,
                rejected = mapOf("Speaker 2" to setOf("Robin Sample")),
            ),
        )
        assertNull(
            IntroNames.eliminate(
                counts,
                mapOf("Speaker 1" to "Alex"),
                hosts + Candidate("Robin", host = true, fromFeed = false) + casey.copy(host = true),
            ),
        )
    }
}
