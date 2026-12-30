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

    /** The bundled list, as the app loads it. */
    private val common = CommonWords.parse(java.io.File("src/main/assets/${CommonWords.ASSET}").readText())

    /** Show notes like the Soft Skills Engineering episode's that caused the false matches on the TB336FU (#45). */
    private val softSkills = """
        Should I stay at a startup or join one of the big Tech Company teams? Jamison and Dave answer
        listener questions. Shield your time from meetings.
    """.trimIndent()

    private val careful = NameCorrector(NameCorrector.namesIn(listOf(softSkills)), common)

    private fun fixed(c: NameCorrector, text: String) = c.correct(segment(text)).first.words.joinToString(" ") {
        it.text
    }

    @Test
    fun theBundledListHasOrdinaryWordsButNotNames() {
        assertTrue(common.size > 30_000)
        assertTrue("should" in common && "shield" in common && "company" in common)
        assertTrue("jamison" !in common && "baldwin" !in common)
    }

    @Test
    fun ordinaryWordsAreNoLongerReplacedWithCapitalizedShowNotesWords() {
        assertEquals("Shield your calendar from the boss", fixed(careful, "Shield your calendar from the boss"))
        assertEquals("Tech companies hire a lot", fixed(careful, "Tech companies hire a lot"))
    }

    @Test
    fun realNamesAreStillCorrected() {
        val (corrected, changes) = careful.correct(segment("Jameson thinks so"))
        assertEquals("Jamison thinks so", corrected.words.joinToString(" ") { it.text })
        assertEquals(listOf(NameCorrector.Change("Jameson", "Jamison")), changes)
        val withList = NameCorrector(NameCorrector.namesIn(listOf(notes)), common)
        assertEquals("from Baldwin Hardware today", fixed(withList, "from Baldone Hardware today"))
    }

    @Test
    fun contractionsFillersLettersAndAcronymsAreNoSignOfAName() {
        val pixel = NameCorrector(listOf("Like Kimi", "AI Era", "Am I Using"), common)
        for (text in listOf("like I'm", "like I’m", "AI or", "am I wrong?", "Um I think")) {
            assertEquals(text, fixed(pixel, text))
        }
        assertEquals("the real name is still corrected", "Like Kimi", fixed(pixel, "Like Kimmi"))
    }

    @Test
    fun namesMadeOfLettersAndAcronymsAndCommonWordsLeaveTheVocabulary() {
        assertTrue(NameCorrector(listOf("Am I Using", "AI Era", "What's Next", "Don't Panic"), common).isEmpty)
        assertTrue(!NameCorrector(listOf("Jamison's"), common).isEmpty)
    }

    @Test
    fun aRunWithOneUncommonWordAmongThreeNeedsACloserMatch() {
        val show = NameCorrector(listOf("Ask Doctor Jamison"), common)
        assertEquals("Ask Doctor Jamison today", fixed(show, "Ask doctor Jameson today"))
        assertEquals("Ask daughter Jimson today", fixed(show, "Ask daughter Jimson today"))
    }

    @Test
    fun namesMadeOfCommonWordsLeaveTheVocabulary() {
        val withShould = NameCorrector(listOf("Should"), common)
        assertTrue(withShould.isEmpty)
        assertTrue(!NameCorrector(listOf("Should"), emptySet()).isEmpty)
    }

    @Test
    fun onlyAChangeOfNumberIsNoCorrection() {
        assertTrue(NameCorrector.onlyNumberDiffers("tech companies", "tech company"))
        assertTrue(NameCorrector.onlyNumberDiffers("boxes", "box"))
        assertTrue(NameCorrector.onlyNumberDiffers("hosts", "host"))
        assertTrue(!NameCorrector.onlyNumberDiffers("baldone hardware", "baldwin hardware"))
        assertTrue(!NameCorrector.onlyNumberDiffers("glass", "glas"))
        val plural = NameCorrector(listOf("Tech Company"))
        assertEquals("Tech companies hire", fixed(plural, "Tech companies hire"))
    }

    @Test
    fun aNameIsNotJoinedAcrossACommaOrSlash() {
        for (text in listOf("The Punch List, Eric Goranson", "The Punch List/Eric Goranson")) {
            val names = NameCorrector.namesIn(listOf(text))
            assertTrue(names.toString(), names.none { "List Eric" in it })
            assertTrue(names.toString(), "Punch List" in names && "Eric Goranson" in names)
            val show = NameCorrector(names, common)
            assertEquals("with your host Eric Goranson", fixed(show, "with your host Eric Gorinson"))
        }
    }

    @Test
    fun anOrdinaryWordIsNotSwappedForAnotherNextToAName() {
        val show = NameCorrector(NameCorrector.namesIn(listOf("The Punch List Eric Goranson")), common)
        assertEquals("with your host Eric today", fixed(show, "with your host Eric today"))
        assertEquals("with your host Eric Goranson", fixed(show, "with your host Eric Gorinson"))
    }
}
