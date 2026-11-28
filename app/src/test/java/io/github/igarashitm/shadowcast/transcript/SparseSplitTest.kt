package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SparseSplitTest {
    // From a device log: 11.3 s of voiced conversation came back as only its last 12 words.
    private val truncated = "Out of control, and I love it. Like, I have to say."

    @Test
    fun truncatedLongPhraseIsSplit() {
        assertTrue(SparseSplit.shouldSplit(truncated, 38_660, 50_000, depth = 0))
        assertTrue(SparseSplit.shouldSplit(truncated, 38_660, 50_000, depth = 1))
    }

    @Test
    fun splittingStopsAtMaxDepth() {
        assertFalse(SparseSplit.shouldSplit(truncated, 38_660, 50_000, depth = SparseSplit.MAX_DEPTH))
    }

    @Test
    fun ordinarySpeechIsNotSplit() {
        assertFalse(SparseSplit.shouldSplit("so let's wrap our heads around this, okay?", 5_200, 8_200, depth = 0))
    }

    @Test
    fun emptyTextIsNotSplitHere() {
        // Empty results go through the NO_SPEECH retries instead.
        assertFalse(SparseSplit.shouldSplit("", 0, 12_000, depth = 0))
    }

    @Test
    fun partsWinOnlyWithMoreWords() {
        assertTrue(SparseSplit.preferParts(truncated, listOf("Honestly the launch was wild, it's", truncated)))
        assertFalse(SparseSplit.preferParts(truncated, listOf("", truncated)))
        assertFalse(SparseSplit.preferParts(truncated, listOf("Out of control,", "")))
    }
}
