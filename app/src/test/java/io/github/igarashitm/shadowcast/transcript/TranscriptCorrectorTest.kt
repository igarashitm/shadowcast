package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptCorrectorTest {
    private val publisher = listOf(
        TranscriptParagraph(
            "Jerod Santo",
            "Welcome to the Changelog, I am Jerod and with me is Adam Stacoviak as always on this show.",
        ),
        TranscriptParagraph(
            "Adam Stacoviak",
            "Thanks Jerod, today we talk about Kubernetes clusters and how teams run them in production.",
        ),
    )

    private fun recognized(vararg phrases: String): List<TranscriptSegment> {
        var index = 0
        return phrases.mapIndexed { s, text ->
            val words = text.split(' ').map { TranscriptWord(index++, it, s * 10_000L + index * 300, s) }
            TranscriptSegment(s, s * 10_000L, s * 10_000L + 9_000, words)
        }
    }

    private fun text(segments: List<TranscriptSegment>) = segments.joinToString(" | ") { s ->
        s.words.joinToString(" ") { it.text }
    }

    @Test
    fun misheardNamesAreCorrectedFromThePublishersText() {
        val heard = recognized(
            "Welcome to the Changelog, I am Jared and with me is Adam Stackoviac as always on this show.",
            "Thanks Jared, today we talk about Cooper Netties clusters and how teams run them in production.",
        )
        val (fixed, changes) = TranscriptCorrector.correct(heard, publisher)

        assertEquals(
            "Welcome to the Changelog, I am Jerod and with me is Adam Stacoviak as always on this show. | " +
                "Thanks Jerod, today we talk about Cooper Netties clusters and how teams run them in production.",
            text(fixed),
        )
        assertEquals(
            listOf("Jared" to "Jerod", "Stackoviac" to "Stacoviak", "Jared," to "Jerod"),
            changes.map {
                it.from to
                    it.to
            },
        )
        assertEquals(heard.flatMap { it.words }.map { it.startMs }, fixed.flatMap { it.words }.map { it.startMs })
    }

    @Test
    fun wordsThatDontSoundAlikeOrGapsThatDontLineUpStayAsRecognized() {
        val heard = recognized(
            "Welcome to the Changelog, I am Robert and with me is Adam Stacoviak as always on this show.",
            "Thanks Jerod, today we talk about some new Kubernetes clusters and how teams run them in production.",
        )
        val (fixed, changes) = TranscriptCorrector.correct(heard, publisher)

        assertEquals(text(heard), text(fixed))
        assertTrue(changes.isEmpty())
    }

    @Test
    fun nothingMatchesNothingChanges() {
        val heard = recognized("completely different speech about cooking pasta at home tonight")
        assertEquals(heard to emptyList<TranscriptCorrector.Change>(), TranscriptCorrector.correct(heard, publisher))
    }
}
