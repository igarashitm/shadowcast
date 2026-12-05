package io.github.igarashitm.shadowcast.ai

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeGenerationTest {
    /** Stands in for a native runtime: records what happened, in order. */
    private class FakeRuntime(private val stopsWhenCancelled: Boolean = true) {
        val events = mutableListOf<String>()
        var callback: GenerationCallback? = null

        fun generation(onStart: (GenerationCallback) -> Unit = {}) = nativeGeneration(
            start = {
                events += "start"
                callback = it
                onStart(it)
            },
            cancel = {
                events += "cancel"
                if (stopsWhenCancelled) callback?.done()
            },
            close = { events += "close" },
            cancelWaitMs = 1_000,
        )
    }

    @Test
    fun streamsThePiecesAndClosesWhenDone() = runTest {
        val runtime = FakeRuntime()
        val pieces = runtime.generation { callback ->
            callback.text("A piece ")
            callback.text("of cake")
            callback.done()
        }.toList()

        assertEquals(listOf("A piece ", "of cake"), pieces)
        assertEquals(listOf("start", "close"), runtime.events)
    }

    @Test
    fun aCancelledAnswerStopsGeneratingBeforeItsConversationIsClosed() = runTest {
        val runtime = FakeRuntime()
        val first = runtime.generation { callback -> callback.text("Partly") }.first()

        assertEquals("Partly", first)
        assertEquals(listOf("start", "cancel", "close"), runtime.events)
    }

    @Test
    fun aRuntimeThatNeverStopsIsClosedAfterTheWait() = runTest {
        val runtime = FakeRuntime(stopsWhenCancelled = false)
        runtime.generation { callback -> callback.text("Still going") }.first()

        assertEquals(listOf("start", "cancel", "close"), runtime.events)
    }

    @Test
    fun aFailureEndsTheAnswerAndClosesWithoutCancelling() = runTest {
        val runtime = FakeRuntime()
        val failure = CompletableDeferred<Throwable>()
        runCatching {
            runtime.generation { callback -> callback.failed(IllegalStateException("out of memory")) }.toList()
        }.onFailure { failure.complete(it) }

        assertTrue(failure.await() is IllegalStateException)
        assertEquals(listOf("start", "close"), runtime.events)
    }

    @Test
    fun aStartThatThrowsIsClosedWithoutCancelling() = runTest {
        val runtime = FakeRuntime()
        val result = runCatching { runtime.generation { throw IllegalStateException("busy") }.toList() }

        assertTrue(result.isFailure)
        assertEquals(listOf("start", "close"), runtime.events)
    }
}
