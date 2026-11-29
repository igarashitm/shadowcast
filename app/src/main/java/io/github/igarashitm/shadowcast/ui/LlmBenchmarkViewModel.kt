package io.github.igarashitm.shadowcast.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.igarashitm.shadowcast.benchmark.LlmLookupBenchmark
import io.github.igarashitm.shadowcast.benchmark.LlmLookupBenchmarkRunner
import io.github.igarashitm.shadowcast.benchmark.LlmModel
import io.github.igarashitm.shadowcast.benchmark.LlmModels
import io.github.igarashitm.shadowcast.benchmark.LlmRuntimes
import io.github.igarashitm.shadowcast.benchmark.ProcessStats
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.debug.DebugLog
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The LLM lookup benchmark dialog's state; [language] null runs every lookup. */
data class LlmBenchmarkState(
    val models: List<Pair<LlmModel, Boolean>> = emptyList(),
    val modelId: String = LlmModels.ALL.first().id,
    val gpu: Boolean = false,
    val language: String? = null,
    val status: String? = null,
    val busy: Boolean = false,
    val report: String? = null,
)

/**
 * The Debug screen's LLM lookup benchmark (#43), in debuggable builds with a runtime only: asks a
 * candidate model the fixed lookups and reports speed, memory and the answers for the owner to
 * judge. Reports also go to the debug log.
 */
class LlmBenchmarkViewModel(app: Application) : AndroidViewModel(app) {
    private val runner = LlmLookupBenchmarkRunner(
        app,
        File(app.filesDir, "models/llm"),
        app.container.downloader,
        app.container.modelGate,
        app.container.parakeet.engine,
        LlmRuntimes.create(),
    )

    /** False in release builds, which show no benchmark. */
    val available: Boolean = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 && runner.hasRuntime

    private val _state = MutableStateFlow(LlmBenchmarkState())
    val state: StateFlow<LlmBenchmarkState> = _state.asStateFlow()
    private var job: Job? = null

    fun refresh() = _state.update { s -> s.copy(models = LlmModels.ALL.map { it to runner.isDownloaded(it) }) }

    fun selectModel(id: String) = _state.update { it.copy(modelId = id, report = null) }

    fun setGpu(on: Boolean) = _state.update { it.copy(gpu = on) }

    fun setLanguage(language: String?) = _state.update { it.copy(language = language) }

    fun download() {
        val model = LlmModels.of(_state.value.modelId) ?: return
        launchBusy {
            runner.download(model) { done, total ->
                _state.update { it.copy(status = "Downloading ${model.name}: ${done * 100 / total.coerceAtLeast(1)}%") }
            }
            DebugLog.i(TAG, "Downloaded ${model.name} (${model.summary})")
            "Downloaded ${model.name}"
        }
    }

    fun delete() {
        LlmModels.of(_state.value.modelId)?.let(runner::delete)
        refresh()
    }

    fun run() {
        val s = _state.value
        val model = LlmModels.of(s.modelId)?.takeIf(runner::isDownloaded) ?: return
        launchBusy {
            val items = runner.items().filter { s.language == null || it.language == s.language }
            val result = runner.run(model, s.gpu, items) { status -> _state.update { it.copy(status = status) } }
            val report = LlmLookupBenchmark.format(result, ProcessStats.device())
            DebugLog.i(TAG, report)
            _state.update { it.copy(report = report) }
            result.error?.let { "Failed: $it" } ?: "Finished; the report is also in the debug log"
        }
    }

    fun cancel() {
        job?.cancel()
    }

    private fun launchBusy(block: suspend () -> String) {
        if (_state.value.busy) return
        job = viewModelScope.launch {
            _state.update { it.copy(busy = true, status = null) }
            val status = try {
                block()
            } catch (e: CancellationException) {
                _state.update { it.copy(busy = false, status = "Cancelled") }
                throw e
            } catch (e: Exception) {
                DebugLog.e(TAG, "LLM benchmark failed", e)
                "Failed: ${e.message ?: e.javaClass.simpleName}. Check the connection or free space, then try again."
            }
            _state.update { it.copy(busy = false, status = status) }
            refresh()
        }
    }

    private companion object {
        const val TAG = "LlmBenchmark"
    }
}
