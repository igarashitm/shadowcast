package io.github.igarashitm.shadowcast.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkRunner
import io.github.igarashitm.shadowcast.benchmark.AsrModel
import io.github.igarashitm.shadowcast.benchmark.AsrModels
import io.github.igarashitm.shadowcast.benchmark.BenchmarkAudio
import io.github.igarashitm.shadowcast.benchmark.BenchmarkSource
import io.github.igarashitm.shadowcast.benchmark.BenchmarkSources
import io.github.igarashitm.shadowcast.benchmark.GroundTruth
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.transcript.TextTranscript
import io.github.igarashitm.shadowcast.transcript.TimedWord
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A model in the benchmark's list, and whether its files are on the device. */
data class BenchmarkModelOption(val model: AsrModel, val downloaded: Boolean)

/** The ASR benchmark dialog's state; [modelId] null means ML Kit Basic only. */
data class BenchmarkState(
    val models: List<BenchmarkModelOption> = emptyList(),
    val sources: List<BenchmarkSource> = emptyList(),
    val modelId: String? = null,
    val sourceId: String? = null,
    val minutes: Int = BenchmarkSources.MINUTES[1],
    val mlKit: Boolean = true,
    val status: String? = null,
    val busy: Boolean = false,
    val report: String? = null,
)

/**
 * The Debug screen's ASR benchmark (#40), in debuggable builds only: compares candidate offline
 * models with ML Kit Basic on the test podcast or the first minutes of an episode. Models are
 * downloaded on request and can be deleted again; reports also go to the debug log.
 */
class BenchmarkViewModel(app: Application) : AndroidViewModel(app) {
    /** False in release builds, which show no benchmark. */
    val available: Boolean = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private val container = app.container
    private val runner = AsrBenchmarkRunner(
        app,
        File(app.filesDir, "models/asr"),
        container.downloader,
        container.modelGate,
    )
    private val testPodcast = File(app.filesDir, GroundTruth.AUDIO_ASSET)
    private val hasTestPodcast = runCatching { app.assets.list("")?.contains(GroundTruth.AUDIO_ASSET) == true }
        .getOrDefault(false)
    private val _state = MutableStateFlow(BenchmarkState())
    val state: StateFlow<BenchmarkState> = _state.asStateFlow()
    private var job: Job? = null

    /** Refreshes the model and audio lists, when the dialog opens. */
    fun refresh() {
        viewModelScope.launch {
            val episodes = container.episodes.listOnDevice()
            val sources = listOfNotNull(
                BenchmarkSource(
                    BenchmarkSources.TEST_PODCAST_ID,
                    "Test podcast (TTS, ground truth)",
                    hasReference = true,
                )
                    .takeIf { hasTestPodcast },
            ) + BenchmarkSources.order(
                episodes.map {
                    BenchmarkSource(
                        it.id,
                        it.title,
                        hasReference = it.transcriptUrl != null || it.textTranscriptUrl != null,
                        untimed = it.transcriptUrl == null && it.textTranscriptUrl != null,
                    )
                },
            )
            _state.update { s ->
                s.copy(
                    models = AsrModels.ALL.map { BenchmarkModelOption(it, runner.isDownloaded(it)) },
                    sources = sources,
                    modelId = s.modelId ?: AsrModels.ALL.first().id,
                    sourceId = s.sourceId?.takeIf { id -> sources.any { it.id == id } } ?: sources.firstOrNull()?.id,
                )
            }
        }
    }

    fun selectModel(id: String?) = _state.update { it.copy(modelId = id) }

    fun selectSource(id: String) = _state.update { it.copy(sourceId = id) }

    fun setMinutes(minutes: Int) = _state.update { it.copy(minutes = minutes) }

    fun setMlKit(on: Boolean) = _state.update { it.copy(mlKit = on) }

    fun download() {
        val model = selectedModel() ?: return
        launchBusy {
            runner.download(model) { done, total ->
                _state.update { it.copy(status = "Downloading ${model.name}: ${done * 100 / total.coerceAtLeast(1)}%") }
            }
            DebugLog.i(TAG, "Downloaded ${model.name} (${model.summary})")
            "Downloaded ${model.name}"
        }
    }

    fun deleteModel() {
        val model = selectedModel() ?: return
        runner.delete(model)
        refresh()
    }

    fun run() {
        val s = _state.value
        val model = selectedModel()
        if (model != null && !runner.isDownloaded(model)) return
        val sourceId = s.sourceId ?: return
        launchBusy {
            val audio = audio(sourceId, s.minutes)
            val report = runner.run(audio, model, s.mlKit) { status -> _state.update { it.copy(status = status) } }
                .format()
            DebugLog.i(TAG, report)
            _state.update { it.copy(report = report) }
            "Finished; the report is also in the debug log"
        }
    }

    fun cancel() {
        job?.cancel()
    }

    private fun selectedModel(): AsrModel? = _state.value.modelId?.let(AsrModels::of)

    private suspend fun audio(sourceId: String, minutes: Int): BenchmarkAudio {
        if (sourceId == BenchmarkSources.TEST_PODCAST_ID) {
            val app = getApplication<Application>()
            val truth = withContext(Dispatchers.IO) {
                if (!testPodcast.exists()) {
                    app.assets.open(GroundTruth.AUDIO_ASSET).use { input ->
                        testPodcast.outputStream().use { input.copyTo(it) }
                    }
                }
                GroundTruth.parse(app.assets.open(GroundTruth.TRUTH_ASSET).bufferedReader().use { it.readText() })
            }
            return BenchmarkAudio(
                "test podcast",
                testPodcast.toUri(),
                null,
                AsrBenchmarkReport.Reference.Exact("ground-truth.json", truth.sentences.joinToString(" ") { it.text }),
            )
        }
        val episode = container.episodes.get(sourceId) ?: throw IllegalStateException("The episode is gone")
        val uri = episode.uri ?: throw IllegalStateException("\"${episode.title}\" isn't on the device")
        val limitMs = minutes * 60_000L
        val url = episode.transcriptUrl
        val type = episode.transcriptType
        val textUrl = episode.textTranscriptUrl
        val textType = episode.textTranscriptType
        val reference = when {
            url != null && type != null -> {
                val words = container.publisherTranscripts.load(url, type).segments.flatMap { it.words }
                AsrBenchmarkReport.Reference.Transcript(words.map { TimedWord(it.text, it.startMs) })
            }

            textUrl != null && textType != null -> {
                val paragraphs = container.episodes.loadTextTranscript(episode.id)
                    ?: container.publisherTranscripts.loadText(textUrl, textType)
                        .also { container.episodes.saveTextTranscript(episode.id, it) }
                AsrBenchmarkReport.Reference.Untimed(TextTranscript.text(paragraphs).split(Regex("\\s+")))
            }

            else -> null
        }
        return BenchmarkAudio("\"${episode.title}\", first $minutes min", uri, limitMs, reference)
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
                DebugLog.e(TAG, "ASR benchmark failed", e)
                "Failed: ${e.message ?: e.javaClass.simpleName}. Check the connection or free space, then try again."
            }
            _state.update { it.copy(busy = false, status = status) }
            refresh()
        }
    }

    private companion object {
        const val TAG = "AsrBenchmark"
    }
}
