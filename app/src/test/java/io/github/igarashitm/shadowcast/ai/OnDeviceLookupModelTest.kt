package io.github.igarashitm.shadowcast.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.asr.AsrModelStore
import io.github.igarashitm.shadowcast.asr.CrashGuard
import io.github.igarashitm.shadowcast.asr.MarkStore
import io.github.igarashitm.shadowcast.asr.ParakeetEngine
import io.github.igarashitm.shadowcast.debug.Logger
import io.github.igarashitm.shadowcast.download.AudioDownloader
import java.io.File
import java.io.RandomAccessFile
import java.util.Collections
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * The on-device lookup model's lifetime (#43, fc6a9d9): one answer at a time, so a lookup that
 * replaces a cancelled one (another answer language) starts only once the cancelled answer has
 * stopped, the model loaded once for consecutive lookups, and never released while it answers.
 */
@RunWith(AndroidJUnit4::class)
class OnDeviceLookupModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val events: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private var loads = 0
    private var loadMs = 0L
    private var idleMs = 60_000L

    /** Answers like LiteRT-LM: cancelling waits for the native generation to stop, which takes a while. */
    private val llm = object : LoadedLlm {
        override fun answer(prompt: String): Flow<String> = flow {
            events += "start $prompt"
            try {
                emit("Meaning: ")
                if (prompt == "slow") awaitCancellation()
                emit("easy")
            } finally {
                withContext(NonCancellable) {
                    delay(STOP_MS)
                    events += "end $prompt"
                }
            }
        }

        override fun close() {
            events += "closed"
        }
    }

    private val runtime = object : LlmRuntime {
        override val name = "fake"

        override fun load(model: File, cacheDir: File, gpu: Boolean): LoadedLlm {
            loads++
            if (loadMs > 0) events += "loading"
            Thread.sleep(loadMs)
            return llm
        }
    }

    /** The Japanese model's runtime, whose events say so. */
    private val japanese = object : LlmRuntime {
        override val name = "fake Japanese"
        override val available get() = canExplainInJapanese

        override fun load(model: File, cacheDir: File, gpu: Boolean) = object : LoadedLlm {
            override fun answer(prompt: String): Flow<String> = flow {
                events += "explain $prompt"
                if (prompt == "slow") awaitCancellation()
                emit("訳")
            }

            override fun close() {
                events += "Japanese closed"
            }
        }
    }
    private var canExplainInJapanese = true
    private var lowMemory = false

    private val downloader = AudioDownloader(OkHttpClient()) { Long.MAX_VALUE }

    private val parakeet: ParakeetEngine by lazy {
        val marks = object : MarkStore {
            private val values = mutableMapOf<String, Any?>()

            override fun getString(key: String) = values[key] as String?

            override fun putString(key: String, value: String?) {
                values[key] = value
            }

            override fun getInt(key: String) = values[key] as Int? ?: 0

            override fun putInt(key: String, value: Int) {
                values[key] = value
            }
        }
        val log = object : Logger {
            override fun i(message: String) = Unit

            override fun w(message: String, error: Throwable?) = Unit
        }
        ParakeetEngine(AsrModelStore(folder.newFolder("asr"), downloader), CrashGuard(marks, log), scope)
    }

    private val lookups: OnDeviceLookupModel by lazy {
        val modelDir = folder.newFolder("llm")
        val model = LlmModels.OFFERED.first { it.role == LlmModel.Role.DEFAULT }
        RandomAccessFile(File(modelDir, model.file), "rw").use { it.setLength(model.bytes) }
        for (file in LlmModels.LFM.files) {
            RandomAccessFile(File(modelDir, file.name), "rw").use {
                it.setLength(file.bytes)
            }
        }
        OnDeviceLookupModel(
            LlmModelStore(modelDir, downloader),
            runtime,
            japanese,
            parakeet,
            folder.newFolder("cache"),
            scope,
            idleMs,
            memory = { OnDeviceLookupModel.Memory(1_000_000_000, lowMemory) },
        )
    }

    private fun model() = checkNotNull(lookups.forLookup("en", enabled = true, chosen = null))

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun aReplacingLookupStartsOnlyOnceTheCancelledAnswerHasStopped() = runBlocking {
        val model = model()
        val first = launch(Dispatchers.Default) { model.generate("slow").toList() }
        withTimeout(TIMEOUT_MS) { while ("start slow" !in events) delay(10) }
        first.cancel()
        val answer = withTimeout(TIMEOUT_MS) { model.generate("next").toList() }
        first.join()
        assertEquals(listOf("Meaning: ", "easy"), answer)
        assertEquals(listOf("start slow", "end slow", "start next", "end next"), events.toList())
    }

    @Test
    fun consecutiveLookupsLoadTheModelOnce() = runBlocking {
        val model = model()
        model.generate("one").toList()
        model.generate("two").toList()
        assertEquals(1, loads)
        assertEquals("nothing released between them", 0, events.count { it == "closed" })
    }

    @Test
    fun theModelIsReleasedInTheBackgroundOnlyWhenNotAnswering() = runBlocking {
        val model = model()
        val answering = launch(Dispatchers.Default) { model.generate("slow").toList() }
        withTimeout(TIMEOUT_MS) { while ("start slow" !in events) delay(10) }
        lookups.onBackground()
        delay(STOP_MS)
        assertEquals("kept while answering", 0, events.count { it == "closed" })
        answering.cancel()
        answering.join()
        lookups.onBackground()
        withTimeout(TIMEOUT_MS) { while ("closed" !in events) delay(10) }
        model.generate("again").first()
        assertEquals("loaded again after the release", 2, loads)
    }

    @Test
    fun onlyOneOfTheGeneralAndTheJapaneseModelIsLoaded() = runBlocking {
        val inJapanese = checkNotNull(lookups.inJapanese())
        model().generate("one").toList()
        assertEquals(listOf("訳"), inJapanese.generate("a sentence").toList())
        inJapanese.generate("another").toList()
        model().generate("two").toList()
        assertEquals(
            listOf(
                "start one",
                "end one",
                "closed",
                "explain a sentence",
                "explain another",
                "Japanese closed",
                "start two",
                "end two",
            ),
            events.toList(),
        )
    }

    @Test
    fun shortMemoryReleasesTheModelRightAfterItsAnswer() = runBlocking {
        lowMemory = true
        checkNotNull(lookups.inJapanese()).generate("a sentence").toList()
        withTimeout(TIMEOUT_MS) { while ("Japanese closed" !in events) delay(10) }
    }

    @Test
    fun aDeviceThatCantRunTheJapaneseModelHasNone() {
        canExplainInJapanese = false
        assertEquals(null, lookups.inJapanese())
        assertFalse(lookups.canExplainInJapanese)
    }

    /** Nothing kept the model's memory free before: a cancelled answer started no idle time, and a cancelled load lost the model. */
    @Test
    fun aCancelledLookupsModelIsReleasedOnceIdleToo() = runBlocking {
        idleMs = STOP_MS
        loadMs = STOP_MS
        val model = model()
        for (cancelAt in listOf("loading", "start slow")) {
            events.clear()
            val answering = launch(Dispatchers.Default) { model.generate("slow").toList() }
            withTimeout(TIMEOUT_MS) { while (cancelAt !in events) delay(5) }
            answering.cancel()
            answering.join()
            withTimeout(TIMEOUT_MS) { while ("closed" !in events) delay(10) }
        }
    }

    @Test
    fun askingGeminiReleasesTheModelOnlyAfterTheStoppedAnswerHasEnded() = runBlocking {
        val model = model()
        val answering = launch(Dispatchers.Default) { model.generate("slow").toList() }
        withTimeout(TIMEOUT_MS) { while ("start slow" !in events) delay(10) }
        answering.cancel()
        answering.join()
        val released = lookups.release("asked Gemini")
        assertEquals(LlmModels.OFFERED.first { it.role == LlmModel.Role.DEFAULT }.name, released)
        assertEquals(listOf("start slow", "end slow", "closed"), events.toList())
        assertEquals("nothing left to release", null, lookups.release("asked Gemini"))
    }

    /**
     * Stands in for a transcription's next phrase: it waits for the same turn at the memory
     * ([ParakeetEngine.withoutModel]); recognizing itself needs native code.
     */
    private fun CoroutineScope.transcribe() = launch(Dispatchers.Default) {
        parakeet.withoutModel("test") { events += "transcribed" }
    }

    @Test
    fun aWaitingTranscriptionRunsOnlyAfterBothStepsOfAnAnswer() = runBlocking {
        var waiting: Job? = null
        withTimeout(TIMEOUT_MS) {
            model().answering { generate ->
                generate("english").toList()
                waiting = transcribe()
                delay(STOP_MS)
                generate("translation").toList()
            }
            waiting?.join()
        }
        assertEquals(
            listOf("start english", "end english", "start translation", "end translation", "transcribed"),
            events.toList(),
        )
    }

    /** Every lookup during a transcription loaded the model again before (#93). */
    @Test
    fun transcriptionsWaitWithTheOpenCardOnlyWhileTheModelIsLoaded() = runBlocking {
        lookups.hold.cardOpen(true)
        assertFalse("nothing to keep yet", parakeet.heldByLookup())
        model().generate("one").toList()
        assertEquals(true, parakeet.heldByLookup())
        lookups.release("test")
        assertFalse(parakeet.heldByLookup())
    }

    @Test
    fun anAnswerStoppedBetweenItsStepsLetsTheTranscriptionGoOn() = runBlocking {
        for (fails in listOf(false, true)) {
            events.clear()
            val between = CompletableDeferred<Unit>()
            val stop = CompletableDeferred<Unit>()
            val answer = launch(Dispatchers.Default) {
                try {
                    model().answering { generate ->
                        generate("english").toList()
                        between.complete(Unit)
                        stop.await()
                        throw IllegalStateException("failed")
                    }
                } catch (e: IllegalStateException) {
                    if (!fails) throw e
                }
            }
            withTimeout(TIMEOUT_MS) {
                between.await()
                val waiting = transcribe()
                delay(STOP_MS)
                assertFalse("transcribed" in events)
                if (fails) stop.complete(Unit) else answer.cancel()
                waiting.join()
                assertEquals("the next lookup works", 2, model().generate("next").toList().size)
            }
            answer.join()
        }
    }

    private companion object {
        const val STOP_MS = 200L
        const val TIMEOUT_MS = 10_000L
    }
}
