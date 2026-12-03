package io.github.igarashitm.shadowcast.speaker

import io.github.igarashitm.shadowcast.speaker.IntroNames.Candidate
import io.github.igarashitm.shadowcast.speaker.IntroNames.Phrase
import io.github.igarashitm.shadowcast.speaker.IntroPrompt.Answer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntroPromptTest {
    private val alex = Candidate("Alex Example", host = true, fromFeed = true)
    private val robin = Candidate("Robin", host = true, fromFeed = false)
    private val candidates = listOf(alex, robin)

    @Test
    fun thePromptHasTheLabelsKnownNamesCandidatesAndOpening() {
        val prompt = IntroPrompt.prompt(
            listOf(Phrase(0, 0, "Speaker 1", "Hello there."), Phrase(1, 5_000, "Speaker 2", "Hi.")),
            unnamed = listOf("Speaker 2"),
            named = mapOf("Speaker 1" to "Alex Example"),
            candidates = candidates,
        )
        assertTrue(prompt.contains("each of these speakers: Speaker 2."))
        assertTrue(prompt.contains("Already known: Speaker 1 is Alex Example."))
        assertTrue(prompt.contains("feed mentions: Alex Example, Robin."))
        assertTrue(prompt.endsWith("Speaker 1: Hello there.\nSpeaker 2: Hi.\n"))
    }

    @Test
    fun theOpeningIsCutToFitSmallModels() {
        val long = "word ".repeat(400)
        val phrases = (0 until 10).map { Phrase(it, it * 1_000L, "Speaker 1", long) }
        val prompt = IntroPrompt.prompt(phrases, listOf("Speaker 1"), emptyMap(), emptyList())
        assertTrue(prompt.substringAfter("Transcript:").length <= IntroPrompt.MAX_CHARS + 2)
    }

    @Test
    fun answersMatchingACandidateOrSureAreTaken() {
        val answer = """
            Here you go:
            {"Speaker 1": {"name": "Alex", "sure": false},
             "Speaker 2": {"name": "Jordan Visitor", "sure": true},
             "Speaker 3": {"name": "Sam", "sure": false},
             "Speaker 4": {"name": "unknown", "sure": true},
             "Speaker 9": {"name": "Robin", "sure": true}}
        """.trimIndent()
        val parsed = IntroPrompt.parse(answer, listOf("Speaker 1", "Speaker 2", "Speaker 3", "Speaker 4"), candidates)
        assertEquals(
            mapOf(
                "Speaker 1" to Answer("Alex Example", alex, sure = false),
                "Speaker 2" to Answer("Jordan Visitor", null, sure = true),
            ),
            parsed,
        )
    }

    @Test
    fun brokenOrDuplicateAnswersAreDropped() {
        val labels = listOf("Speaker 1", "Speaker 2")
        assertTrue(IntroPrompt.parse("I can't tell.", labels, candidates).isEmpty())
        assertTrue(IntroPrompt.parse("{not json}", labels, candidates).isEmpty())
        val twice = """{"Speaker 1": {"name": "Alex"}, "Speaker 2": {"name": "Alex Example", "sure": true}}"""
        assertTrue(IntroPrompt.parse(twice, labels, candidates).isEmpty())
        val tooLong = """{"Speaker 1": {"name": "${"x".repeat(80)}", "sure": true}}"""
        assertFalse(IntroPrompt.parse(tooLong, labels, candidates).containsKey("Speaker 1"))
    }
}
