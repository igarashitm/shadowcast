package io.github.igarashitm.shadowcast.transcript

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TranscriptionPauseTest {
    private val pause = TranscriptionPause()
    private val events = mutableListOf<String>()
    private val transcription = flow<Unit> {
        events += "transcribing"
        try {
            awaitCancellation()
        } finally {
            events += "stopped"
        }
    }

    /** Transcribes whenever it isn't paused, as transcribing ahead does. */
    private fun TestScope.transcribeAhead(): Job = backgroundScope.launch {
        pause.paused.collectLatest { paused -> if (!paused) pause.gated(transcription).collect {} }
    }

    @Test
    fun theBenchmarkStartsOnceTranscribingStoppedAndItGoesOnAfterwards() = runTest {
        transcribeAhead()
        runCurrent()
        val done = CompletableDeferred<Unit>()
        val benchmark = launch {
            pause.whilePaused {
                events += "benchmark"
                done.await()
            }
        }
        runCurrent()
        assertEquals(listOf("transcribing", "stopped", "benchmark"), events)
        done.complete(Unit)
        benchmark.join()
        runCurrent()
        assertEquals("transcribing", events.last())
    }

    @Test
    fun aCancelledOrFailedBenchmarkEndsThePause() = runTest {
        val cancelled = launch { pause.whilePaused { awaitCancellation() } }
        runCurrent()
        assertTrue(pause.paused.first())
        cancelled.cancel()
        runCurrent()
        assertFalse(pause.paused.first())

        runCatching { pause.whilePaused { error("failed") } }
        assertFalse(pause.paused.first())
    }

    @Test
    fun cancellingWhileStillWaitingForATranscriptionEndsThePause() = runTest {
        backgroundScope.launch { pause.gated(transcription).collect {} }
        runCurrent()
        val benchmark = launch { pause.whilePaused { events += "benchmark" } }
        runCurrent()
        assertEquals(listOf("transcribing"), events)
        benchmark.cancel()
        runCurrent()
        assertFalse(pause.paused.first())
    }

    @Test
    fun aTranscriptionStartedDuringTheBenchmarkWaitsForItsEnd() = runTest {
        val done = MutableStateFlow(false)
        launch { pause.whilePaused { done.first { it } } }
        runCurrent()
        backgroundScope.launch { pause.gated(transcription).collect {} }
        runCurrent()
        assertEquals(emptyList<String>(), events)
        done.value = true
        runCurrent()
        assertEquals(listOf("transcribing"), events)
    }

    @Test
    fun aFinishedTranscriptionHoldsNothingUp() = runTest {
        pause.gated(emptyFlow<Unit>()).collect {}
        assertEquals("ran", pause.whilePaused { "ran" })
    }

    @Test
    fun overlappingBenchmarksPauseUntilTheLastOneEnds() = runTest {
        pause.whilePaused {
            pause.whilePaused {}
            assertTrue(pause.paused.first())
        }
        assertFalse(pause.paused.first())
    }
}
