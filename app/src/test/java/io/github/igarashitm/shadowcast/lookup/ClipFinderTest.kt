package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.asr.TimedToken
import io.github.igarashitm.shadowcast.debug.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ClipFinderTest {
    private val lines = mutableListOf<String>()
    private val log = object : Logger {
        override fun i(message: String) {
            lines += message
        }

        override fun w(message: String, error: Throwable?) {
            lines += message
        }
    }
    private val asked = mutableListOf<LongRange>()
    private val search =
        ClipSearch(listOf("a", "lot", "of", "rigor", "here"), 3..3, 0..4, 20_000, 26_000, 21_500, "en")
    private val words = Heard.Words(
        listOf("a", "lot", "of", "rigor", "here").mapIndexed { i, w ->
            TimedToken(
                w,
                23_000L + i * 400,
                23_300L + i * 400,
            )
        },
        loadMs = 0,
    )

    private fun TestScope.finder(hear: (suspend () -> Heard)?) =
        ClipFinder(backgroundScope, log, clock = { currentTime }) {
            hear?.let {
                RangeRecognizer { from, to ->
                    asked += from..to
                    it()
                }
            }
        }

    @Test
    fun theWordIsFoundInItsPhraseAndPadded() = runTest {
        assertEquals(24_100L..24_700L, finder { words }.find(search))
        assertEquals("the phrase and a little around it", listOf(19_500L..26_500L), asked)
        assertTrue("$lines", "estimated at 21500 ms, found at 24200 ms (+2700 ms)" in lines.single())
        assertFalse("no transcript text", "rigor" in lines.single())
    }

    @Test
    fun aSecondTapUsesTheRememberedAnswer() = runTest {
        val finder = finder { words }
        val first = finder.find(search)
        assertEquals(first, finder.find(search))
        assertEquals(1, asked.size)
        finder.forget()
        finder.find(search)
        assertEquals(2, asked.size)
    }

    @Test
    fun aWordNotFoundIsRememberedToo() = runTest {
        val finder = finder { Heard.Words(listOf(TimedToken("music", 0, 100)), 0) }
        assertNull(finder.find(search))
        assertNull(finder.find(search))
        assertEquals(1, asked.size)
    }

    @Test
    fun nothingIsSearchedWithoutAModelOrInJapaneseOrTooLong() = runTest {
        assertNull(finder(null).find(search))
        val finder = finder { words }
        assertNull(finder.find(search.copy(language = "ja")))
        assertNull(finder.find(search.copy(toMs = 80_000)))
        assertEquals(emptyList<LongRange>(), asked)
    }

    @Test
    fun aFailureFallsBackAndIsTriedAgain() = runTest {
        var error = true
        val finder = finder { if (error) error("out of memory") else words }
        assertNull(finder.find(search))
        assertTrue("out of memory" in lines.single())
        error = false
        assertEquals(24_100L..24_700L, finder.find(search))
        assertNull(finder { Heard.Failed("Parakeet is busy") }.find(search))
    }

    @Test
    fun theTimeLimitDoesntWaitForALoadThatCantStop() = runTest {
        val finder = finder {
            withContext(NonCancellable) { delay(60_000) }
            words
        }
        assertNull(finder.find(search))
        assertEquals(ClipFinder.TIME_LIMIT_MS, currentTime)
        assertTrue("$lines", "time limit" in lines.single())
    }

    @Test
    fun cancellingStopsTheRecognition() = runTest {
        val stopped = CompletableDeferred<Unit>()
        var played = false
        val finder = finder {
            try {
                awaitCancellation()
            } finally {
                stopped.complete(Unit)
            }
        }
        val job = launch {
            finder.find(search)
            played = true
        }
        runCurrent()
        job.cancel()
        runCurrent()
        assertTrue(stopped.isCompleted)
        assertFalse(played)
    }
}
