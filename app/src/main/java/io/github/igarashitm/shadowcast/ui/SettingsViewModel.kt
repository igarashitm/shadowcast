package io.github.igarashitm.shadowcast.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.igarashitm.shadowcast.asr.AsrModel
import io.github.igarashitm.shadowcast.asr.ModelAdvisor
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.data.RefreshWorker
import io.github.igarashitm.shadowcast.data.Retranscribe
import io.github.igarashitm.shadowcast.data.retranscribeCandidate
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.settings.Settings
import io.github.igarashitm.shadowcast.speaker.ModelChoice
import io.github.igarashitm.shadowcast.speaker.ModelState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** App settings; changes that affect background refresh reschedule it. */
class SettingsViewModel(private val app: Application) : AndroidViewModel(app) {
    private val store = app.container.settings
    val settings: StateFlow<Settings> = store.settings

    private val speakerModels = app.container.speakerModels

    private val transcribed = app.container.episodes.observeTranscribed()
        .map { list -> list.map { it.retranscribeCandidate() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Engines that made the on-device transcripts of downloaded episodes, with how many each. */
    val transcriptEngines: StateFlow<List<Pair<String?, Int>>> = transcribed
        .map(Retranscribe::engines)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Queues every eligible episode made with [engine] to be transcribed again. */
    fun retranscribeMadeWith(engine: String?) {
        val ids = Retranscribe.madeWith(transcribed.value, engine)
        app.container.retranscribe.update { it.add(ids) }
        DebugLog.i("Transcription", "Queued ${ids.size} episodes made with ${engine ?: "an unrecorded engine"}")
    }

    fun cancelRetranscription() {
        app.container.retranscribe.update { it.cancel() }
        DebugLog.i("Transcription", "Cancelled the re-transcription queue")
    }
    private val parakeet = app.container.parakeet

    /** Each speech recognition model's download state, by id. */
    val asrModels: StateFlow<Map<String, ModelState>> = app.container.asrModels.states

    /** This device's Parakeet recommendation, worked out when Settings opens. */
    val advice: ModelAdvisor.Advice by lazy { parakeet.advice() }

    fun chooseParakeetModel(model: AsrModel) = parakeet.choose(model)

    fun downloadParakeetModel(model: AsrModel) = parakeet.download(model)

    fun deleteParakeetModel(model: AsrModel) = parakeet.delete(model)

    val defaultSpeakerModel: StateFlow<ModelState> = speakerModels.default
    val customSpeakerModel: StateFlow<ModelState> = speakerModels.custom

    /** Downloads the default speaker model; turning speaker labels on starts it too. */
    fun downloadSpeakerModel() {
        app.container.appScope.launch { speakerModels.downloadDefault() }
    }

    /** Uses a speaker model file the user downloaded themselves. */
    fun importSpeakerModel(uri: Uri) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)?.use { speakerModels.import(it) } }
            if (speakerModels.custom.value is ModelState.Ready) update { it.copy(speakerModel = ModelChoice.Custom) }
        }
    }

    fun removeCustomSpeakerModel() {
        speakerModels.deleteCustom()
        update { it.copy(speakerModel = ModelChoice.Default) }
    }

    fun update(change: (Settings) -> Settings) {
        val before = store.current
        store.update(change)
        val after = store.current
        if (before.refreshHours != after.refreshHours || before.refreshUnmeteredOnly != after.refreshUnmeteredOnly) {
            RefreshWorker.schedule(app, after)
        }
        if (after.speakerLabels && after.speakerModel == ModelChoice.Default &&
            speakerModels.default.value !is ModelState.Ready
        ) {
            downloadSpeakerModel()
        }
    }
}
