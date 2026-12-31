package io.github.igarashitm.shadowcast.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.igarashitm.shadowcast.ai.LlmModel
import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.ai.LlmRuntimes
import io.github.igarashitm.shadowcast.benchmark.LlmLookupBenchmark
import io.github.igarashitm.shadowcast.benchmark.LlmLookupBenchmarkRunner
import io.github.igarashitm.shadowcast.benchmark.ProcessStats
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.debug.DebugLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The LLM lookup benchmark dialog's state; [language] is the set to run (an item's
 * `LlmLookupBenchmark.Item.group`: "en", "ja", or "en-ja" for English explained in Japanese), null
 * for every lookup. [selected] are the
 * models a run asks, side by side ([GEMINI_ID] for Gemini Nano, offered when [geminiAvailable]);
 * [modelId] is the one Download and Delete act on.
 */
data class LlmBenchmarkState(
    val models: List<Pair<LlmModel, Boolean>> = emptyList(),
    val modelId: String = LlmModels.ALL.first().id,
    val selected: Set<String> = setOf(LlmModels.ALL.first().id),
    val geminiAvailable: Boolean = false,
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
        app.container.llmModels,
        app.container.modelGate,
        app.container.parakeet.engine,
        LlmRuntimes.create(),
        app.container.translator,
    )

    /** False in release builds, which show no benchmark. */
    val available: Boolean = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 && runner.hasRuntime

    private val _state = MutableStateFlow(LlmBenchmarkState())
    val state: StateFlow<LlmBenchmarkState> = _state.asStateFlow()
    private var job: Job? = null

    fun refresh() {
        _state.update { s -> s.copy(models = LlmModels.ALL.map { it to runner.isDownloaded(it) }) }
        viewModelScope.launch {
            val gemini = runner.geminiAvailable()
            _state.update { s ->
                s.copy(
                    geminiAvailable = gemini,
                    selected = if (gemini) {
                        s.selected
                    } else {
                        s.selected -
                            GEMINI_ID
                    },
                )
            }
        }
    }

    /** Tapping a model adds it to the run or takes it out; a downloadable one also becomes Download and Delete's. */
    fun selectModel(id: String) = _state.update {
        it.copy(
            modelId = if (id == GEMINI_ID) it.modelId else id,
            selected = if (id in it.selected) it.selected - id else it.selected + id,
            report = null,
        )
    }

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

    /** Asks every selected model the lookups, one model after another, and reports them side by side. */
    fun run() {
        val s = _state.value
        val models = LlmModels.ALL.filter { it.id in s.selected }
        if (models.any { !runner.isDownloaded(it) }) return
        val withGemini = GEMINI_ID in s.selected && s.geminiAvailable
        if (models.isEmpty() && !withGemini) return
        launchBusy {
            _state.update { it.copy(report = null) }
            val questions = runner.items().filter { s.language == null || it.group == s.language }
                .flatMap(LlmLookupBenchmark::questions)
            val status = { text: String -> _state.update { it.copy(status = text) } }
            status("Pausing transcriptions…")
            val runs = getApplication<Application>().container.transcriptionPause.whilePaused {
                models.map { runner.run(it, s.gpu, questions, status) } +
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

    companion object {
        /** Gemini Nano's place in [LlmBenchmarkState.selected]. */
        const val GEMINI_ID = "gemini-nano"
        private const val TAG = "LlmBenchmark"
    }
}
