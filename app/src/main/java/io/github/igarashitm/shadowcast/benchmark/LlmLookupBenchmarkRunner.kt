package io.github.igarashitm.shadowcast.benchmark

import android.content.Context
import io.github.igarashitm.shadowcast.ai.LlmModel
import io.github.igarashitm.shadowcast.ai.LlmModelStore
import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.ai.LlmRuntime
import io.github.igarashitm.shadowcast.ai.LoadedLlm
import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.asr.ParakeetEngine
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.lookup.GeminiNano
import io.github.igarashitm.shadowcast.lookup.LanguageModel
import io.github.igarashitm.shadowcast.lookup.Translator
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs the LLM lookup benchmark (#43) on a device: downloads a candidate ([LlmModels]) on request
 * into the store lookups use,
 * frees Parakeet's memory, takes the [ModelGate] so transcription waits, loads the model with the
 * debug build's runtime, asks the fixed lookups and samples the app's memory meanwhile. Answers
 * the app would translate are translated with the app's [translator] (#73), whose models download
 * on first use as for a lookup.
 */
class LlmLookupBenchmarkRunner(
    private val context: Context,
    private val store: LlmModelStore,
    private val gate: ModelGate,
    private val parakeet: ParakeetEngine,
    private val runtime: LlmRuntime?,
    private val translator: Translator,
) {
    val hasRuntime: Boolean get() = runtime != null

    private fun file(model: LlmModel) = store.file(model)

    fun isDownloaded(model: LlmModel): Boolean = store.isDownloaded(model)

    suspend fun download(model: LlmModel, progress: (Long, Long) -> Unit) = store.download(model, progress)

    fun delete(model: LlmModel) = store.delete(model)

    private val gemini = GeminiNano()

    /** Whether Gemini Nano's Prompt API can answer here (available or downloadable). */
    suspend fun geminiAvailable(): Boolean =
        runCatching { gemini.availability() }.getOrDefault(LanguageModel.Availability.UNAVAILABLE) !=
            LanguageModel.Availability.UNAVAILABLE

    /**
     * Asks Gemini Nano (Prompt API) the same lookups with the same prompt (#73), downloading its
     * model first as a lookup would. It streams chunks without token counts, so its speed is in
     * characters per second. It runs in AICore, so the memory figure isn't its own.
     */
    suspend fun runGemini(
        questions: List<LlmLookupBenchmark.Question>,
        status: (String) -> Unit,
    ): LlmLookupBenchmark.Run {
        val label = GEMINI_LABEL
        val availability = runCatching { gemini.availability() }.getOrDefault(LanguageModel.Availability.UNAVAILABLE)
        if (availability == LanguageModel.Availability.UNAVAILABLE) {
            return LlmLookupBenchmark.Run(label, GEMINI_RUNTIME, null, null, emptyList(), "Gemini Nano isn't available")
        }
        var downloadMs: Long? = null
        if (availability == LanguageModel.Availability.DOWNLOADABLE) {
            status("Downloading Gemini Nano (not timed)…")
            val started = System.currentTimeMillis()
            gemini.download()?.let { failure ->
                return LlmLookupBenchmark.Run(
                    label,
                    GEMINI_RUNTIME,
                    null,
                    null,
                    emptyList(),
                    "Download failed: $failure",
                )
            }
            downloadMs = System.currentTimeMillis() - started
            DebugLog.i(TAG, "Downloaded Gemini Nano in $downloadMs ms")
        }
        val llm = object : LoadedLlm {
            override fun answer(prompt: String) = gemini.generate(prompt)

            override fun close() = Unit
        }
        return gate.withModel {
            val answers = questions.mapIndexed { i, question ->
                status("Gemini Nano: ${i + 1} of ${questions.size} (${question.item.expression})")
                LlmLookupBenchmark.ask(llm, question, countsTokens = false, translate = ::translate)
            }
            LlmLookupBenchmark.Run(label, GEMINI_RUNTIME, null, null, answers)
        }
    }

    fun items(): List<LlmLookupBenchmark.Item> =
        LlmLookupBenchmark.parse(context.assets.open(LlmLookupBenchmark.ASSET).bufferedReader().use { it.readText() })

    /** Translates an English answer into [target], downloading the translation models first if needed. */
    private suspend fun translate(text: String, target: String): String {
        if (!translator.isReady(ENGLISH, target)) translator.download(ENGLISH, target)
        return translator.translate(text, ENGLISH, target)
    }

    suspend fun run(
        model: LlmModel,
        gpu: Boolean,
        questions: List<LlmLookupBenchmark.Question>,
        status: (String) -> Unit,
    ): LlmLookupBenchmark.Run {
        val runtimeName = runtime?.name ?: "none"
        val label = "${model.name} (${model.summary})"
        val llmRuntime = runtime
            ?: return LlmLookupBenchmark.Run(
                label,
                runtimeName,
                null,
                null,
                emptyList(),
                "This build has no LLM runtime",
            )
        if (!parakeet.unloadNow("the LLM lookup benchmark needs the memory")) {
            return LlmLookupBenchmark.Run(
                label,
                runtimeName,
                null,
                null,
                emptyList(),
                "A transcription is using Parakeet. Pause it (close the player), then run the benchmark again.",
            )
        }
        val backend = "$runtimeName, ${if (gpu) "GPU" else "CPU"}"
        return gate.withModel {
            coroutineScope {
                var peak = ProcessStats.residentBytes()
                val sampler = launch(Dispatchers.Default) {
                    while (isActive) {
                        peak = maxOf(peak ?: 0, ProcessStats.residentBytes() ?: 0)
                        delay(RSS_SAMPLE_MS)
                    }
                }
                try {
                    status("Loading ${model.name}…")
                    val started = System.currentTimeMillis()
                    val llm = try {
                        withContext(Dispatchers.Default) { llmRuntime.load(file(model), context.cacheDir, gpu) }
                    } catch (e: Exception) {
                        DebugLog.e(TAG, "Couldn't load ${model.name}", e)
                        return@coroutineScope LlmLookupBenchmark.Run(
                            label,
                            backend,
                            null,
                            peak,
                            emptyList(),
                            e.toString(),
                        )
                    }
                    val loadMs = System.currentTimeMillis() - started
                    DebugLog.i(TAG, "Loaded ${model.name} in $loadMs ms ($backend)")
                    val answers = llm.use {
                        questions.mapIndexed { i, question ->
                            status("${model.name}: ${i + 1} of ${questions.size} (${question.item.expression})")
                            withContext(Dispatchers.Default) {
                                LlmLookupBenchmark.ask(llm, question, translate = ::translate)
                            }
                        }
                    }
                    LlmLookupBenchmark.Run(label, backend, loadMs, peak, answers)
                } finally {
                    sampler.cancel()
                }
            }
        }
    }

    companion object {
        const val GEMINI_LABEL = "Gemini Nano (Prompt API)"
        private const val GEMINI_RUNTIME = "AICore"
        private const val TAG = "LlmBenchmark"
        private const val RSS_SAMPLE_MS = 250L
        private const val ENGLISH = "en"
    }
}
