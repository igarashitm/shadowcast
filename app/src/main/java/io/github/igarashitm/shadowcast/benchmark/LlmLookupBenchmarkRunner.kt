package io.github.igarashitm.shadowcast.benchmark

import android.content.Context
import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.asr.ParakeetEngine
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.download.AudioDownloader
import io.github.igarashitm.shadowcast.speaker.SpeakerModelStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs the LLM lookup benchmark (#43) on a device: downloads a candidate ([LlmModels]) on request,
 * frees Parakeet's memory, takes the [ModelGate] so transcription waits, loads the model with the
 * debug build's runtime, asks the fixed lookups and samples the app's memory meanwhile.
 */
class LlmLookupBenchmarkRunner(
    private val context: Context,
    private val dir: File,
    private val downloader: AudioDownloader,
    private val gate: ModelGate,
    private val parakeet: ParakeetEngine,
    private val runtime: LlmRuntime?,
) {
    val hasRuntime: Boolean get() = runtime != null

    private fun file(model: LlmModel) = File(dir, model.file)

    fun isDownloaded(model: LlmModel): Boolean = file(model).length() == model.bytes

    suspend fun download(model: LlmModel, progress: (Long, Long) -> Unit) {
        val out = file(model)
        if (out.length() != model.bytes) {
            downloader.download(model.url, out, minFreeBytes = model.bytes * 2) { bytes, _ ->
                progress(bytes, model.bytes)
            }
        }
        val sha = withContext(Dispatchers.IO) { SpeakerModelStore.sha256(out) }
        if (out.length() != model.bytes || sha != model.sha256) {
            out.delete()
            throw IOException("${model.file} is damaged (size or SHA-256 doesn't match)")
        }
    }

    fun delete(model: LlmModel) {
        file(model).delete()
    }

    fun items(): List<LlmLookupBenchmark.Item> =
        LlmLookupBenchmark.parse(context.assets.open(LlmLookupBenchmark.ASSET).bufferedReader().use { it.readText() })

    suspend fun run(
        model: LlmModel,
        gpu: Boolean,
        items: List<LlmLookupBenchmark.Item>,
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
                        items.mapIndexed { i, item ->
                            status("${model.name}: ${i + 1} of ${items.size} (${item.expression})")
                            withContext(Dispatchers.Default) { LlmLookupBenchmark.ask(llm, item) }
                        }
                    }
                    LlmLookupBenchmark.Run(label, backend, loadMs, peak, answers)
                } finally {
                    sampler.cancel()
                }
            }
        }
    }

    private companion object {
        const val TAG = "LlmBenchmark"
        const val RSS_SAMPLE_MS = 250L
    }
}
