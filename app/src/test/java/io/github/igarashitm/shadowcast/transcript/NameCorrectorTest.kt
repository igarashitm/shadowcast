package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NameCorrectorTest {
    private fun segment(text: String): TranscriptSegment {
        val words = text.split(' ').mapIndexed { i, w -> TranscriptWord(10 + i, w, 1_000L + i * 300, 4) }
        return TranscriptSegment(4, 1_000, 5_000, words)
    }

    private val notes = """
        This episode is brought to you by Baldwin Hardware and Root Quencher. Today Linda talks with
        Samantha Greene about the history of the kitchen. Learn more at baldwinhardware.com.
    """.trimIndent()

    private val corrector = NameCorrector(NameCorrector.namesIn(listOf("Around the House", "Linda Park", notes)))

    @Test
    fun findsNamesInMetadata() {
        val names = NameCorrector.namesIn(listOf(notes))
        assertTrue(names.toString(), "Baldwin Hardware" in names)
        assertTrue(names.toString(), "Root Quencher" in names)
        assertTrue(names.toString(), "Samantha Greene" in names)
        assertTrue(names.toString(), "Today" !in names && "This" !in names)
    }

    @Test
    fun fixesSoundAlikeNames() {
        val (fixed, changes) = corrector.correct(segment("Thanks to Baldone Hardware, and to Rook Quencher."))

        assertEquals("Thanks to Baldwin Hardware, and to Root Quencher.", fixed.words.joinToString(" ") { it.text })
        assertEquals(
            listOf(
                NameCorrector.Change("Baldone Hardware,", "Baldwin Hardware"),
                NameCorrector.Change("Rook Quencher.", "Root Quencher"),
            ),
            changes,
        )
        assertEquals(segment("x").words.first().startMs, fixed.words.first().startMs)
        assertEquals((10..17).toList(), fixed.words.map { it.index })
    }

    @Test
    fun fixesSingleNames() {
        val (fixed, _) = corrector.correct(segment("I spoke with Samanta about it"))
        assertEquals("I spoke with Samantha about it", fixed.words.joinToString(" ") { it.text })
    }

    @Test
    fun leavesOrdinaryWordsAlone() {
        for (text in listOf(
            "some hardware in the house",
            "Some people like the kitchen",
            "Linda said hello",
            "I bought a root",
        )) {
            val (fixed, changes) = corrector.correct(segment(text))
            assertEquals(text, fixed.words.joinToString(" ") { it.text })
            assertTrue(text, changes.isEmpty())
        }
    }

    @Test
    fun nothingToDoWithoutNames() {
        val empty = NameCorrector(emptyList())
        assertTrue(empty.isEmpty)
        assertEquals(segment("Baldone Hardware"), empty.correct(segment("Baldone Hardware")).first)
    }

    @Test
    fun phoneticKeysMergeSpellings() {
        assertEquals(NameCorrector.phoneticKey("Baldwin"), NameCorrector.phoneticKey("Baldone"))
        assertEquals(NameCorrector.phoneticKey("Philip"), NameCorrector.phoneticKey("Filip"))
        assertEquals(NameCorrector.phoneticKey("Katherine"), NameCorrector.phoneticKey("Catherine"))
        assertEquals("", NameCorrector.phoneticKey("123"))
        assertEquals(3, NameCorrector.distance("kitten", "sitting"))
    }
}
