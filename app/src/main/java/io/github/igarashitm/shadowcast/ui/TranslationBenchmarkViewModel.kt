package io.github.igarashitm.shadowcast.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.igarashitm.shadowcast.ai.CatPrompt
import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.ai.LlmRuntimes
import io.github.igarashitm.shadowcast.benchmark.ProcessStats
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Direction
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Variant
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmarkRunner
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmarkSettings
import io.github.igarashitm.shadowcast.benchmark.TranslationModel
import io.github.igarashitm.shadowcast.benchmark.TranslationModelStore
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.settings.BenchmarkSettingsStore
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The translation benchmark dialog's state: each model's missing files, and what a run compares. */
data class TranslationBenchmarkState(
    val missing: Map<TranslationModel, List<String>> = emptyMap(),
    /** Whether CAT-Translate is on the device, or null where it can't run. */
    val catReady: Boolean? = null,
    val settings: TranslationBenchmarkSettings = TranslationBenchmarkSettings(),
    val status: String? = null,
    val busy: Boolean = false,
    val report: String? = null,
)

/**
 * The Debug screen's translation benchmark (#88), in debuggable builds only: ML Kit against
 * ElanMT-BT and M2M100 on FLEURS, a spoken set, the test podcast's script and sentences with an
 * expression to look up. Its text is all synthetic or CC BY, so the report also goes to the debug log.
 */
class TranslationBenchmarkViewModel(private val app: Application) : AndroidViewModel(app) {
    private val runner = TranslationBenchmarkRunner(
        app,
        TranslationModelStore(File(app.filesDir, "models/translation"), app.container.downloader),
        app.container.llmModels,
        app.container.translator,
        app.container.downloader,
        app.container.modelGate,
        app.container.parakeet.engine,
    )

    /** False in release builds, which show no benchmark. */
    val available: Boolean = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private val lookupModels = app.container.llmModels
    private val settingsStore = BenchmarkSettingsStore(app)
    private val _state = MutableStateFlow(TranslationBenchmarkState(settings = settingsStore.translation))
    val state: StateFlow<TranslationBenchmarkState> = _state.asStateFlow()
    private var job: Job? = null

    fun refresh() = _state.update { s ->
        s.copy(
            missing = TranslationModel.entries.associateWith(runner.store::missing),
            catReady = lookupModels.isDownloaded(LlmModels.CAT).takeIf { LlmRuntimes.translating().available },
        )
    }

    fun toggleVariant(variant: Variant) = choose {
        it.copy(variants = if (variant in it.variants) it.variants - variant else it.variants + variant)
    }

    fun toggleDirection(direction: Direction) = choose {
        it.copy(directions = if (direction in it.directions) it.directions - direction else it.directions + direction)
    }

    fun setFleursCount(count: Int) = choose { it.copy(fleursCount = count) }

    fun setLookupOnly(only: Boolean) = choose { it.copy(lookupOnly = only) }

    /** Every choice is remembered. */
    private fun choose(change: (TranslationBenchmarkSettings) -> TranslationBenchmarkSettings) {
        _state.update { it.copy(settings = change(it.settings)) }
        settingsStore.translation = _state.value.settings
    }

    fun download(model: TranslationModel) = launchBusy {
        runner.store.download(model) { done, total ->
            _state.update { it.copy(status = "Downloading ${model.label}: ${done * 100 / total.coerceAtLeast(1)}%") }
        }
        DebugLog.i(TAG, "Downloaded ${model.label}")
        "Downloaded ${model.label}"
    }

    fun deleteCat() {
        lookupModels.delete(LlmModels.CAT)
        refresh()
    }

    /** Downloads CAT-Translate, which the lookups' model store keeps. */
    fun downloadCat() = launchBusy {
        lookupModels.download(LlmModels.CAT) { done, total ->
            _state.update { it.copy(status = "Downloading ${LlmModels.CAT.name}: ${done * 100 / total}%") }
        }
        "Downloaded ${LlmModels.CAT.name}"
    }

    /** Copies the picked files into [model]'s folder; files the model doesn't use are skipped and named. */
    fun load(model: TranslationModel, uris: List<Uri>) = launchBusy {
        val kept = ArrayList<String>()
        val skipped = ArrayList<String>()
        for (uri in uris) {
            val name = displayName(uri) ?: uri.lastPathSegment ?: "?"
            _state.update { it.copy(status = "Copying $name…") }
            val stored = app.contentResolver.openInputStream(uri)?.use { runner.store.import(model, name, it) }
            if (stored != null) kept += stored else skipped += name
        }
        val missing = runner.store.missing(model)
        DebugLog.i(TAG, "Loaded ${kept.joinToString()} for ${model.label}; skipped ${skipped.joinToString()}")
        buildString {
            append("${model.label}: copied ${kept.size} file(s)")
            if (skipped.isNotEmpty()) append("; skipped ${skipped.joinToString()}")
            append(if (missing.isEmpty()) "; ready" else "; still missing ${missing.joinToString()}")
        }
    }

    fun delete(model: TranslationModel) {
        runner.store.delete(model)
        refresh()
    }

    fun run() {
        val s = _state.value
        val plan = TranslationBenchmark.runs(s.settings)
        if (plan.isEmpty()) return
        launchBusy {
            _state.update { it.copy(status = "Getting the sentences…", report = null) }
            val sets = runner.sets(s.settings)
            val status = { text: String -> _state.update { it.copy(status = text) } }
            status("Pausing transcriptions…")
            app.container.onDeviceLookup.release("the translation benchmark needs the memory")
            val runs = app.container.transcriptionPause.whilePaused {
                plan.map { (variant, direction) -> runner.run(variant, direction, sets, status) }
            }
            val device = "${ProcessStats.device()}; ONNX Runtime on the CPU with ${runner.threads} threads, " +
                "llama.cpp with ${CatPrompt.THREADS}; " +
                "peak RSS sampled every 250 ms"
            val report = TranslationBenchmark.report(device, sets, runs)
            DebugLog.i(TAG, report)
            _state.update { it.copy(report = report) }
            runs.firstNotNullOfOrNull { it.error }?.let { "Finished, but a run didn't: $it" }
                ?: "Finished; the report is also in the debug log"
        }
    }

    fun cancel() {
        job?.cancel()
    }

    private fun displayName(uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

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
                DebugLog.e(TAG, "Translation benchmark failed", e)
                "Failed: ${e.message ?: e.javaClass.simpleName}. Check the connection or free space, then try again."
            }
            _state.update { it.copy(busy = false, status = status) }
            refresh()
        }
    }

    private companion object {
        const val TAG = "TranslationBenchmark"
    }
}
