package io.github.igarashitm.shadowcast.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.data.RefreshWorker
import io.github.igarashitm.shadowcast.settings.Settings
import io.github.igarashitm.shadowcast.speaker.ModelChoice
import io.github.igarashitm.shadowcast.speaker.ModelState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** App settings; changes that affect background refresh reschedule it. */
class SettingsViewModel(private val app: Application) : AndroidViewModel(app) {
    private val store = app.container.settings
    val settings: StateFlow<Settings> = store.settings

    private val speakerModels = app.container.speakerModels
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
