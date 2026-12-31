package io.github.igarashitm.shadowcast.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.igarashitm.shadowcast.ai.LlmModel
import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.ai.LlmRuntimes
import io.github.igarashitm.shadowcast.benchmark.LlmBenchmarkSettings
import io.github.igarashitm.shadowcast.benchmark.LlmLookupBenchmark
import io.github.igarashitm.shadowcast.benchmark.LlmLookupBenchmarkRunner
import io.github.igarashitm.shadowcast.benchmark.ProcessStats
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.settings.BenchmarkSettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The LLM lookup benchmark dialog's state; Gemini Nano is offered when [geminiAvailable]. */
data class LlmBenchmarkState(
    val models: List<Pair<LlmModel, Boolean>> = emptyList(),
    val settings: LlmBenchmarkSettings = LlmBenchmarkSettings(),
    val geminiAvailable: Boolean = false,
    val status: String? = null,
    val busy: Boolean = false,
    val report: String? = null,
) {
    /** Something is chosen that can run: every chosen model is downloaded, and Gemini Nano alone needs to be there. */
    val canRun: Boolean
        get() = models.none { (model, downloaded) -> model.id in settings.selected && !downloaded } &&
            settings.selected.any { it != LlmBenchmarkSettings.GEMINI_ID || geminiAvailable }
}

/**
 * The Debug screen's LLM lookup benchmark (#43), in debuggable builds with a runtime only: asks a
 * candidate model the fixed lookups and reports speed, memory and the answers for the owner to
 * judge. Reports also go to the debug log.
 */
class LlmBenchmarkViewModel(app: Application) : AndroidViewModel(app) {
    private val runner = LlmLookupBenchmarkRunner(
        app,
        app.container.llmModels,
        app.container.modelGate,
        app.container.parakeet.engine,
        LlmRuntimes.create(),
        app.container.translator,
    )

    /** False in release builds, which show no benchmark. */
    val available: Boolean = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 && runner.hasRuntime

    private val store = BenchmarkSettingsStore(app)
    private val _state = MutableStateFlow(LlmBenchmarkState(settings = store.llm))
    val state: StateFlow<LlmBenchmarkState> = _state.asStateFlow()
    private var job: Job? = null

    fun refresh() {
        _state.update { s -> s.copy(models = LlmModels.ALL.map { it to runner.isDownloaded(it) }) }
        viewModelScope.launch {
            val gemini = runner.geminiAvailable()
            _state.update { it.copy(geminiAvailable = gemini) }
        }
    }

    /** Tapping a model adds it to the run or takes it out; a downloadable one also becomes Download and Delete's. */
    fun selectModel(id: String) {
        choose {
            it.copy(
                modelId = if (id == LlmBenchmarkSettings.GEMINI_ID) it.modelId else id,
                selected = if (id in it.selected) it.selected - id else it.selected + id,
            )
        }
        _state.update { it.copy(report = null) }
    }

    fun setGpu(on: Boolean) = choose { it.copy(gpu = on) }

    fun setLanguage(language: String?) = choose { it.copy(language = language) }

    /** Every choice is remembered. */
    private fun choose(change: (LlmBenchmarkSettings) -> LlmBenchmarkSettings) {
        _state.update { it.copy(settings = change(it.settings)) }
        store.llm = _state.value.settings
    }

    fun download() {
        val model = LlmModels.of(_state.value.settings.modelId) ?: return
        launchBusy {
            runner.download(model) { done, total ->
                _state.update { it.copy(status = "Downloading ${model.name}: ${done * 100 / total.coerceAtLeast(1)}%") }
            }
            DebugLog.i(TAG, "Downloaded ${model.name} (${model.summary})")
            "Downloaded ${model.name}"
        }
    }

    fun delete() {
        LlmModels.of(_state.value.settings.modelId)?.let(runner::delete)
        refresh()
    }

    /** Asks every selected model the lookups, one model after another, and reports them side by side. */
    fun run() {
        val s = _state.value
        val models = LlmModels.ALL.filter { it.id in s.settings.selected }
        if (models.any { !runner.isDownloaded(it) }) return
        val withGemini = LlmBenchmarkSettings.GEMINI_ID in s.settings.selected && s.geminiAvailable
        if (models.isEmpty() && !withGemini) return
        launchBusy {
            _state.update { it.copy(report = null) }
            val questions = runner.items().filter { s.settings.language == null || it.group == s.settings.language }
                .flatMap(LlmLookupBenchmark::questions)
            val status = { text: String -> _state.update { it.copy(status = text) } }
            status("Pausing transcriptions…")
            val runs = getApplication<Application>().container.transcriptionPause.whilePaused {
                models.map { runner.run(it, s.settings.gpu, questions, status) } +
                    listOfNotNull(if (withGemini) runner.runGemini(questions, status) else null)
            }
            val report = LlmLookupBenchmark.formatComparison(runs, ProcessStats.device())
            DebugLog.i(TAG, report)
            _state.update { it.copy(report = report) }
            runs.firstNotNullOfOrNull { it.error }?.let { "Finished, with a failure: $it" }
                ?: "Finished; the report is also in the debug log"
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
