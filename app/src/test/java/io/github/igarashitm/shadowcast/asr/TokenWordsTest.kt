package io.github.igarashitm.shadowcast.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TokenWordsTest {
    @Test
    fun tokensJoinIntoWordsWithMeasuredTimes() {
        val words = TokenWords.words(
            listOf("▁Hel", "lo", ",", "▁world", "."),
            floatArrayOf(0.10f, 0.20f, 0.30f, 0.50f, 0.90f),
            floatArrayOf(0.10f, 0.10f, 0.04f, 0.40f, 0.04f),
            phraseStartMs = 10_000,
            phraseEndMs = 11_500,
        )
        assertEquals(
            listOf(TimedToken("Hello,", 10_100, 10_340), TimedToken("world.", 10_500, 10_940)),
            words,
        )
    }

    @Test
    fun spaceMarkedTokensAndMissingDurationsWork() {
        val words = TokenWords.words(
            listOf(" so", " it", "'s", " fine"),
            floatArrayOf(0f, 0.3f, 0.4f, 0.6f),
            null,
            0,
            2_000,
        )
        assertEquals(listOf("so" to 0L, "it's" to 300L, "fine" to 600L), words?.map { it.text to it.startMs })
        assertEquals(400L, words?.get(1)?.endMs)
    }

    @Test
    fun timesStayInsideThePhrase() {
        val words = TokenWords.words(listOf("▁late"), floatArrayOf(3f), floatArrayOf(1f), 0, 2_000)
        assertEquals(listOf(TimedToken("late", 2_000, 2_000)), words)
    }

    @Test
    fun missingOrMismatchedTimestampsAskForAnEstimate() {
        assertNull(TokenWords.words(listOf("▁a", "▁b"), floatArrayOf(), null, 0, 1_000))
        assertNull(TokenWords.words(listOf("▁a", "▁b"), floatArrayOf(0f), null, 0, 1_000))
        assertEquals(emptyList<TimedToken>(), TokenWords.words(emptyList(), floatArrayOf(), null, 0, 1_000))
    }

    @Test
    fun domainsSplitAtTheDotAreJoined() {
        val words = TokenWords.words(
            listOf("▁on", "▁fly", ".", "▁IO", "▁and", "▁Depot", ".", "▁Dev", ",", "▁done", ".", "▁So"),
            FloatArray(12) { it * 0.2f },
            null,
            0,
            5_000,
        )
        assertEquals(listOf("on", "fly.io", "and", "Depot.dev,", "done.", "So"), words?.map { it.text })
        assertEquals(200L to 600L, words?.get(1)?.let { it.startMs to it.endMs })
    }

    @Test
    fun sentencesEndingInOrdinaryWordsStayApart() {
        val words =
            listOf(
                TimedToken("it.", 0, 100),
                TimedToken("So", 200, 300),
                TimedToken("a.", 400, 500),
                TimedToken("io", 600, 700),
            )
        assertEquals(listOf("it.", "So", "a.", "io"), TokenWords.joinDomains(words).map { it.text })
    }
}
