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

    @Test
    fun datesAcronymsAndInflectionsFromTheDeviceStayAsRecognized() {
        val reference = listOf(
            TranscriptParagraph(
                "Jerod Santo",
                "We met on November at the AI conference and wanted to talk, and we started early " +
                    "because everybody's " +
                    "something's coming up with Stacoviak and friends here today.",
            ),
        )
        val heard = recognized(
            "We met on November9th, at the AIE conference and want to talk, and we start early because everybody " +
                "something coming up with Stackoviac and friends here today.",
        )
        val (fixed, changes) = TranscriptCorrector.correct(heard, reference)

        assertEquals(listOf("Stackoviac" to "Stacoviak"), changes.map { it.from to it.to })
        assertTrue(text(fixed).contains("November9th, at the AIE conference and want to talk, and we start early"))
        assertTrue(text(fixed).contains("because everybody something coming"))
    }

    @Test
    fun protectedWordsAndStems() {
        assertTrue(TranscriptCorrector.protected("9th"))
        assertTrue(TranscriptCorrector.protected("AIE"))
        assertTrue(TranscriptCorrector.protected("GitHub's").not())
        assertTrue(TranscriptCorrector.protected("I").not())
        assertEquals("want", TranscriptCorrector.stem("wanted"))
        assertEquals("try", TranscriptCorrector.stem("tried"))
        assertEquals("start", TranscriptCorrector.stem("starting"))
        assertEquals("everybody", TranscriptCorrector.stem("everybody's"))
        assertEquals("bus", TranscriptCorrector.stem("bus"))
        assertTrue(TranscriptCorrector.inflectionOnly("something", "somethings"))
        assertTrue(TranscriptCorrector.inflectionOnly("tried", "try"))
        assertTrue(TranscriptCorrector.inflectionOnly("jared", "jerod").not())
    }
}
