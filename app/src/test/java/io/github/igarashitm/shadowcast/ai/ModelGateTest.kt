package io.github.igarashitm.shadowcast.ai

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelGateTest {
    @Test
    fun lookupRunsBetweenPhrases() = runBlocking {
        val gate = ModelGate()
        val order = mutableListOf<String>()
        val lookupQueued = CompletableDeferred<Unit>()

        val transcription = launch {
            for (phrase in 1..3) {
                gate.withModel {
                    order += "phrase $phrase"
                    if (phrase == 1) lookupQueued.await()
                }
                yield()
            }
        }
        launch {
            yield() // let phrase 1 take the gate first
            lookupQueued.complete(Unit)
            gate.withModel { order += "lookup" }
        }
        transcription.join()

        assertEquals(listOf("phrase 1", "lookup", "phrase 2", "phrase 3"), order)
    }

    @Test
    fun recognizesBusyErrors() {
        val aicore = IllegalStateException("AICore failed with error type 2-INFERENCE_ERROR and error code 9-BUSY")
        assertTrue(ModelGate.isBusy(RuntimeException("[ErrorCode 9] Request cannot be processed", aicore)))
        assertTrue(ModelGate.isBusy(RuntimeException("wrapper", aicore)))
        assertFalse(ModelGate.isBusy(RuntimeException("NO_SPEECH_DETECTED")))
    }
}
