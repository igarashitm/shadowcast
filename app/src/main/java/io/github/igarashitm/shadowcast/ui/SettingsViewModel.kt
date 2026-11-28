package io.github.igarashitm.shadowcast.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.data.RefreshWorker
import io.github.igarashitm.shadowcast.settings.Settings
import kotlinx.coroutines.flow.StateFlow

/** App settings; changes that affect background refresh reschedule it. */
class SettingsViewModel(private val app: Application) : AndroidViewModel(app) {
    private val store = app.container.settings
    val settings: StateFlow<Settings> = store.settings

    fun update(change: (Settings) -> Settings) {
        val before = store.current
        store.update(change)
        val after = store.current
        if (before.refreshHours != after.refreshHours || before.refreshUnmeteredOnly != after.refreshUnmeteredOnly) {
            RefreshWorker.schedule(app, after)
        }
    }
}
