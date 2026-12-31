package io.github.igarashitm.shadowcast.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.igarashitm.shadowcast.asr.AsrModel
import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkRunner
import io.github.igarashitm.shadowcast.benchmark.BenchmarkAudio
import io.github.igarashitm.shadowcast.benchmark.BenchmarkSource
import io.github.igarashitm.shadowcast.benchmark.BenchmarkSources
import io.github.igarashitm.shadowcast.benchmark.BenchmarkSpan
import io.github.igarashitm.shadowcast.benchmark.Fleurs
import io.github.igarashitm.shadowcast.benchmark.FleursSet
import io.github.igarashitm.shadowcast.benchmark.GroundTruth
import io.github.igarashitm.shadowcast.benchmark.PublisherReference
import io.github.igarashitm.shadowcast.benchmark.SpeakerReportRunner
import io.github.igarashitm.shadowcast.benchmark.UserReference
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.data.sourceFacts
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.transcript.TextTranscript
import io.github.igarashitm.shadowcast.transcript.TimedWord
import io.github.igarashitm.shadowcast.transcript.TranscriptSource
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
    /** Where in an episode the run starts (#60), unless a reference file sets it. */
    val startMinutes: Int = 0,
    /** How many FLEURS clips a run takes. */
    val clips: Int = Fleurs.CLIP_COUNTS.first(),
    val mlKit: Boolean = true,
    /** Also run ML Kit Advanced (Gemini Nano), offered for the [advancedLanguages] the device has it for. */
    val mlKitAdvanced: Boolean = false,
    val advancedLanguages: Set<String> = emptySet(),
    val status: String? = null,
    val busy: Boolean = false,
    val report: String? = null,
    /** The owner's reference file for the chosen episode, as described in the dialog, or null. */
    val referenceFile: String? = null,
    /** Engines of the last episode run, whose output can be saved as a draft reference. */
    val draftEngines: List<String> = emptyList(),
    /** The loaded reference names speakers, so the Speaker report can use them as ground truth. */
    val referenceHasSpeakers: Boolean = false,
    /** The loaded reference has times, so it sets where the run starts and ends. */
    val referenceSetsSpan: Boolean = false,
    /** What the current run covers, e.g. "20 min from 10:00", as it was when the run started; null without a run. */
    val running: String? = null,
) {
    /** A run begins: nothing of an earlier one is left to copy or save, also if this one is cancelled or fails. */
    fun started(running: String): BenchmarkState = copy(report = null, draftEngines = emptyList(), running = running)
}

/**
 * The Debug screen's ASR benchmark (#40), in debuggable builds only: compares candidate offline
 * models with ML Kit Basic on the test podcast or the first minutes of an episode. Models are
 * downloaded on request and can be deleted again; reports also go to the debug log.
 */
class BenchmarkViewModel(app: Application) : AndroidViewModel(app) {
    /** False in release builds, which show no benchmark. */
    val available: Boolean = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private val container = app.container
    private val runner = AsrBenchmarkRunner(app, container.asrModels, container.modelGate)
    private val testPodcast = File(app.filesDir, GroundTruth.AUDIO_ASSET)
    private val hasTestPodcast = runCatching { app.assets.list("")?.contains(GroundTruth.AUDIO_ASSET) == true }
        .getOrDefault(false)
    private val _state = MutableStateFlow(BenchmarkState())
    val state: StateFlow<BenchmarkState> = _state.asStateFlow()
    private var job: Job? = null

    /**
     * The owner's reference file (#60) for one episode, read into memory from where they keep it;
     * never copied anywhere, and gone when the app closes.
     */
    private var userReference: Pair<String, UserReference>? = null
    private var lastRun: Pair<BenchmarkAudio, AsrBenchmarkReport>? = null
    private val fleurs = FleursSet(File(app.filesDir, "benchmark/fleurs-ja"), container.downloader)

    /** Refreshes the model and audio lists, when the dialog opens. */
    fun refresh() {
        viewModelScope.launch {
            val advanced = runner.advancedLanguages(listOf(Languages.ENGLISH, Languages.JAPANESE))
            _state.update {
                it.copy(
                    advancedLanguages = advanced,
                    mlKitAdvanced =
                        it.mlKitAdvanced && advanced.isNotEmpty(),
                )
            }
        }
        viewModelScope.launch {
            val episodes = container.episodes.listOnDevice()
            val sources = listOfNotNull(
                BenchmarkSource(
                    BenchmarkSources.TEST_PODCAST_ID,
                    "Test podcast (TTS, ground truth)",
                    hasReference = true,
                )
                    .takeIf { hasTestPodcast },
            ) +
                BenchmarkSource(
                    BenchmarkSources.FLEURS_ID,
                    "FLEURS ja test (read speech, CC BY 4.0)",
                    hasReference = true,
                ) +
                BenchmarkSources.order(
                    episodes.map {
                        val publisher = PublisherReference.of(it.sourceFacts())
                        BenchmarkSource(it.id, it.title, hasReference = publisher != null, publisher)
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

    fun selectSource(id: String) {
        if (userReference?.first != id) userReference = null
        _state.update {
            it.copy(
                sourceId = id,
                referenceFile = described(id),
                referenceHasSpeakers = hasSpeakers(id),
                referenceSetsSpan = setsSpan(id),
            )
        }
    }

    fun setMinutes(minutes: Int) = _state.update { it.copy(minutes = minutes) }

    fun setStartMinutes(minutes: Int) = _state.update { it.copy(startMinutes = minutes) }

    fun setClips(count: Int) = _state.update { it.copy(clips = count) }

    /** Reads the owner's reference file for the chosen episode; it stays where it is and is read only now. */
    fun loadReference(uri: Uri) {
        val sourceId = _state.value.sourceId ?: return
        launchBusy {
            val text = withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                    it.readBytes().decodeToString()
                }
            } ?: throw IllegalStateException("Couldn't read the file")
            val reference = UserReference.parse(text)
            require(reference.lines.isNotEmpty()) { "The file has no reference lines" }
            userReference = sourceId to reference
            _state.update {
                it.copy(
                    referenceFile = described(sourceId),
                    referenceHasSpeakers = hasSpeakers(sourceId),
                    referenceSetsSpan = setsSpan(sourceId),
                )
            }
            DebugLog.i(TAG, "Loaded a reference file: ${described(sourceId)}")
            "Loaded the reference"
        }
    }

    fun clearReference() {
        userReference = null
        _state.update { it.copy(referenceFile = null, referenceHasSpeakers = false, referenceSetsSpan = false) }
    }

    /** Writes [engine]'s output of the last episode run as a draft reference to [uri], for the owner to correct. */
    fun saveDraft(uri: Uri, engine: Int) {
        val (audio, report) = lastRun ?: return
        val run = report.runs.getOrNull(engine) ?: return
        launchBusy {
            val draft = UserReference.draft(run.engine, run.phrases, audio.startMs + report.audioMs)
            withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use {
                    it.write(draft.toByteArray())
                }
                    ?: throw IllegalStateException("Couldn't write the file")
            }
            "Saved a draft reference from ${run.engine}"
        }
    }

    /**
     * The Speaker report (#41) on the chosen episode's reference span, with the reference file's
     * speakers as ground truth: real Japanese voices with known speakers.
     */
    fun speakerReport() {
        val sourceId = _state.value.sourceId ?: return
        val reference = userReference?.takeIf { it.first == sourceId }?.second ?: return
        val span = BenchmarkSpan.of(_state.value.startMinutes, _state.value.minutes, reference)
        launchBusy {
            started(span.label)
            val episode = container.episodes.get(sourceId) ?: throw IllegalStateException("The episode is gone")
            val model = container.speakerModels.file(container.settings.current.speakerModel)
                ?: throw IllegalStateException("Download the speaker model in Settings first")
            _state.update { it.copy(status = "Embedding the reference span…") }
            val report = SpeakerReportRunner(getApplication()).run(
                episode,
                model,
                reference.speakerSegments(),
                span.limitMs,
                span.startMs,
            )
            DebugLog.i("Speakers", report)
            _state.update { it.copy(report = report) }
            "Speaker report finished; it is also in the debug log"
        }
    }

    private fun described(sourceId: String): String? = userReference?.takeIf {
        it.first == sourceId
    }?.second?.let { r ->
        val span = r.startMs?.let { start ->
            " from ${UserReference.formatTime(start)}" +
                (r.spanEndMs?.let { " to ${UserReference.formatTime(it)}" } ?: "")
        }.orEmpty()
        "${r.lines.size} lines$span" + if (r.lines.any { it.speaker != null }) ", with speakers" else ""
    }

    private fun setsSpan(sourceId: String): Boolean =
        userReference?.takeIf { it.first == sourceId }?.second?.startMs != null

    private fun hasSpeakers(sourceId: String): Boolean = userReference?.takeIf {
        it.first == sourceId
    }?.second?.lines?.any { it.speaker != null && it.startMs != null } ==
        true

    fun setMlKit(on: Boolean) = _state.update { it.copy(mlKit = on) }

    fun setMlKitAdvanced(on: Boolean) = _state.update { it.copy(mlKitAdvanced = on) }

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
        val file = userReference?.takeIf { it.first == sourceId }?.second
        val span = BenchmarkSpan.of(s.startMinutes, s.minutes, file)
        launchBusy {
            started(BenchmarkSources.running(sourceId, s.clips, span))
            val audio = audio(sourceId, s.clips, span, file)
            _state.update { it.copy(status = "Pausing other transcriptions…") }
            val result = container.transcriptionPause.whilePaused {
                // An idle Parakeet of the app's own would count towards the peak memory.
                container.parakeet.engine.unloadNow("the ASR benchmark needs the memory")
                runner.run(
                    audio,
                    model,
                    s.mlKit,
                    status = { status -> _state.update { it.copy(status = status) } },
                    mlKitAdvanced = s.mlKitAdvanced && audio.language in s.advancedLanguages,
                )
            }
            val report = result.format()
            DebugLog.i(TAG, report)
            lastRun = (audio to result).takeIf { audio.clips == null && sourceId != BenchmarkSources.TEST_PODCAST_ID }
            _state.update { st ->
                st.copy(
                    report = report,
                    draftEngines = lastRun?.second?.runs?.filter {
                        it.phrases.isNotEmpty()
                    }?.map { it.engine }.orEmpty(),
                )
            }
            "Finished; the report is also in the debug log"
        }
    }

    private fun started(running: String) {
        lastRun = null
        _state.update { it.started(running) }
    }

    fun cancel() {
        job?.cancel()
    }

    private fun selectedModel(): AsrModel? = _state.value.modelId?.let(AsrModels::of)

    private suspend fun audio(
        sourceId: String,
        clipCount: Int,
        span: BenchmarkSpan,
        file: UserReference?,
    ): BenchmarkAudio {
        if (sourceId == BenchmarkSources.FLEURS_ID) {
            val clips = fleurs.prepare(clipCount) { status -> _state.update { it.copy(status = status) } }
            require(clips.isNotEmpty()) { "No FLEURS clips could be prepared" }
            return BenchmarkAudio(
                "FLEURS ja test, ${clips.size} clips",
                clips.first().second.toUri(),
                null,
                AsrBenchmarkReport.Reference.Clips(
                    "FLEURS ja test (CC BY 4.0)",
                    clips.map { (clip, _) -> AsrBenchmarkReport.Reference.Clip(clip.id, clip.text) },
                ),
                language = Languages.JAPANESE,
                clips = clips.map { it.second.toUri() },
            )
        }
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
        val podcast = episode.podcastId?.let { container.database.podcasts().get(it) }
        val language = Languages.resolve(
            podcast?.languageOverride,
            episode.languageOverride,
            podcast?.language,
            container.settings.current.studyLanguage,
        )
        val label = "\"${episode.title}\", ${span.label}"
        if (file != null) {
            val reference = if (file.startMs != null) {
                AsrBenchmarkReport.Reference.Exact("the owner's reference file", file.text)
            } else {
                AsrBenchmarkReport.Reference.Untimed(listOf(file.text))
            }
            return BenchmarkAudio(
                label,
                uri,
                span.limitMs,
                reference,
                startMs = span.startMs,
                language = language,
                notes = file.conventions + "Reference: the owner's own file, read on the device only",
            )
        }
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

            PublisherReference.of(episode.sourceFacts()) == PublisherReference.SAVED ->
                container.episodes.loadTranscript(episode.id, TranscriptSource.PUBLISHER)
                    .flatMap { it.words }.map { TimedWord(it.text, it.startMs) }
                    .takeIf { it.isNotEmpty() }
                    ?.let { AsrBenchmarkReport.Reference.Transcript(it, saved = true) }

            else -> null
        }
        return BenchmarkAudio(
            label,
            uri,
            span.limitMs,
            reference,
            startMs = span.startMs,
            language = language,
        )
    }

    private fun launchBusy(block: suspend () -> String) {
        if (_state.value.busy) return
        job = viewModelScope.launch {
            _state.update { it.copy(busy = true, status = null) }
            val status = try {
                block()
            } catch (e: CancellationException) {
                _state.update { it.copy(busy = false, status = "Cancelled", running = null) }
                throw e
            } catch (e: Exception) {
                DebugLog.e(TAG, "ASR benchmark failed", e)
                "Failed: ${e.message ?: e.javaClass.simpleName}. Check the connection or free space, then try again."
            }
            _state.update { it.copy(busy = false, status = status, running = null) }
            refresh()
        }
    }

    private companion object {
        const val TAG = "AsrBenchmark"
    }
}
