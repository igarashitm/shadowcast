package io.github.igarashitm.shadowcast.ai

import io.github.igarashitm.shadowcast.asr.ParakeetEngine
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.lookup.AnswerPath
import io.github.igarashitm.shadowcast.lookup.LanguageModel
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Explains lookups with a downloaded open model where Gemini Nano isn't available (#43), as a
 * [LanguageModel] for the lookup's explainer, which holds the [ModelGate] while it answers.
 *
 * Memory: Parakeet (up to 1 GB) and the model (0.5–1.5 GB) can't share a 4 GB device, so each
 * answer, with all its prompts, runs inside [ParakeetEngine.withoutModel], and transcription waits
 * for it: swapping the models between an answer and its translation cost 7 of 28 s (#73). The model stays
 * loaded for [idleMs] for the next lookup (loading takes seconds), and is closed first whenever
 * Parakeet is about to load again ([ParakeetEngine.beforeLoad]) or the app leaves the screen.
 * A transcription waits with that while more lookups are likely ([LookupHold]).
 */
class OnDeviceLookupModel(
    private val store: LlmModelStore,
    private val runtime: LlmRuntime,
    private val japanese: LlmRuntime,
    private val parakeet: ParakeetEngine,
    private val cacheDir: File,
    private val scope: CoroutineScope,
    private val idleMs: Long = IDLE_MS,
    /** Asked around each answer: since Android 14, apps on screen aren't told when memory runs short. */
    private val memory: () -> Memory? = { null },
    /** When transcriptions wait for the next lookup. */
    val hold: LookupHold = LookupHold(),
) {
    /** The device's free memory in bytes, and whether Android calls it [low]. */
    data class Memory(val available: Long, val low: Boolean) {
        override fun toString() = "${available / 1_000_000} MB free" + if (low) ", which is low" else ""
    }

    private val lock = Mutex()

    /**
     * One conversation at a time: a lookup that replaces a cancelled one (a new selection, another
     * answer language) starts only once the cancelled answer has stopped and freed its conversation.
     */
    private val generating = Mutex()

    @Volatile
    private var loaded: Pair<LlmModel, LoadedLlm>? = null
    private var idle: Job? = null
    private var answering = 0

    init {
        parakeet.beforeLoad = { close("Parakeet needs the memory") }
        parakeet.heldByLookup = { loaded != null && hold.holds() }
    }

    /**
     * The model a lookup in [language] uses, or null when the feature is off or none is downloaded;
     * [pathOverride] (a debug setting) replaces its catalogue answer path.
     */
    fun forLookup(
        language: String,
        enabled: Boolean,
        chosen: String?,
        pathOverride: AnswerPath? = null,
    ): LanguageModel? {
        if (!enabled) return null
        val model = LlmChoice.forLookup(language, chosen, store.installed()) ?: return null
        return languageModel(model, AnswerPath.effective(model.answerPath, pathOverride))
    }

    /** Whether this device can run [LlmModels.LFM] at all; it isn't offered otherwise. */
    val canExplainInJapanese: Boolean get() = japanese.available

    /**
     * [LlmModels.LFM], which explains English in Japanese (#93), or null when it isn't downloaded or
     * can't run here. It takes the same place in memory as the explaining
     * models, so only one of them is ever loaded, and never together with Parakeet.
     */
    fun inJapanese(): LanguageModel? =
        if (store.isDownloaded(LlmModels.LFM) && canExplainInJapanese) languageModel(LlmModels.LFM) else null

    private fun languageModel(model: LlmModel, path: AnswerPath = model.answerPath): LanguageModel =
        object : LanguageModel {
            override suspend fun availability() = LanguageModel.Availability.AVAILABLE

            override suspend fun download(): String? = null

            override fun generate(prompt: String): Flow<String> = flow {
                answering { generate -> emitAll(generate(prompt)) }
            }

            override suspend fun answering(block: suspend ((String) -> Flow<String>) -> Unit) =
                withLoaded(model) { llm ->
                    block { prompt -> flow { generating.withLock { emitAll(llm.answer(prompt)) } } }
                }

            override val modelName: String = model.name

            override val answerPath = path
        }

    fun onBackground() {
        scope.launch { close("the app went to the background") }
    }

    /** Android is short of memory while the app is on screen. */
    fun onLowMemory() {
        scope.launch { close("the device is short of memory") }
    }

    /**
     * Unloads the model now, for a lookup handed to Gemini (#89), and returns its name, or null when
     * none was loaded. The caller stops the running answer first and waits for it, so its native
     * generation has ended ([LoadedLlm]'s cancel) before the model is closed.
     */
    suspend fun release(why: String): String? = close(why)

    /** Runs [block] with [model] loaded and Parakeet out of memory, until it ends, fails or is cancelled. */
    private suspend fun withLoaded(model: LlmModel, block: suspend (LoadedLlm) -> Unit) {
        parakeet.withoutModel("an on-device lookup with ${model.name}") {
            val llm = lock.withLock {
                idle?.cancel()
                answering++
                try {
                    loaded?.takeIf { it.first == model }?.second ?: load(model)
                } catch (e: Exception) {
                    answered()
                    throw e
                }
            }
            try {
                block(llm)
            } finally {
                withContext(NonCancellable) { lock.withLock { answered() } }
            }
        }
    }

    /** One answer less, however it ended; after the last one the model is released once idle for [idleMs]. */
    private fun answered() {
        answering--
        if (answering > 0) return
        idle?.cancel()
        if (memory()?.low == true) {
            idle = scope.launch { close("the device is short of memory") }
            return
        }
        idle = scope.launch {
            delay(idleMs)
            close("idle for ${idleMs / 1000} s")
        }
    }

    /**
     * Loads [model] in place of any other. A lookup cancelled meanwhile still gets it into [loaded]:
     * loading can't be interrupted, and a model nobody holds would stay in memory for good.
     */
    private suspend fun load(model: LlmModel): LoadedLlm = withContext(NonCancellable) {
        loaded?.second?.close()
        loaded = null
        memory()?.let { DebugLog.i(TAG, "Loading ${model.name}: $it") }
        val started = System.currentTimeMillis()
        val runtime = if (model.role == LlmModel.Role.JAPANESE) japanese else runtime
        val llm = withContext(Dispatchers.Default) { runtime.load(store.file(model), cacheDir, gpu = false) }
        DebugLog.i(TAG, "Loaded ${model.name} in ${System.currentTimeMillis() - started} ms")
        loaded = model to llm
        llm
    }

    private suspend fun close(why: String): String? = lock.withLock {
        if (answering > 0) return@withLock null
        idle?.cancel()
        val (model, llm) = loaded ?: return@withLock null
        llm.close()
        loaded = null
        DebugLog.i(TAG, "Released ${model.name} ($why)")
        model.name
    }

    private companion object {
        const val TAG = "Llm"
        const val IDLE_MS = 60_000L
    }
}
