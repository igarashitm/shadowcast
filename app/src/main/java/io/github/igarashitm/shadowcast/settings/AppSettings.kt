package io.github.igarashitm.shadowcast.settings

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** App-wide preferences. Defaults favor battery and data: feeds are tiny, audio waits for Wi-Fi. */
data class Settings(
    val refreshHours: Int = 6,
    val refreshUnmeteredOnly: Boolean = false,
    val downloadUnmeteredOnly: Boolean = true,
    /** Maximum space for downloads, or null for no limit. */
    val storageLimitGb: Int? = null,
    /** Remove downloads this many days after the episode was played, or null to keep them. */
    val deletePlayedAfterDays: Int? = null,
) {
    companion object {
        val REFRESH_HOURS = listOf(1, 3, 6, 12, 24)
        val STORAGE_LIMITS_GB = listOf(null, 1, 2, 5, 10, 20)
        val DELETE_PLAYED_DAYS = listOf(null, 1, 7)
    }
}

/** Stores [Settings] in SharedPreferences and publishes changes. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()
    val current: Settings get() = _settings.value

    fun update(change: (Settings) -> Settings) {
        val next = change(_settings.value)
        prefs.edit {
            putInt(KEY_REFRESH_HOURS, next.refreshHours)
            putBoolean(KEY_REFRESH_UNMETERED, next.refreshUnmeteredOnly)
            putBoolean(KEY_DOWNLOAD_UNMETERED, next.downloadUnmeteredOnly)
            putInt(KEY_STORAGE_LIMIT, next.storageLimitGb ?: 0)
            putInt(KEY_DELETE_PLAYED, next.deletePlayedAfterDays ?: 0)
        }
        _settings.value = next
    }

    private fun read(): Settings {
        val defaults = Settings()
        return Settings(
            refreshHours = prefs.getInt(KEY_REFRESH_HOURS, defaults.refreshHours),
            refreshUnmeteredOnly = prefs.getBoolean(KEY_REFRESH_UNMETERED, defaults.refreshUnmeteredOnly),
            downloadUnmeteredOnly = prefs.getBoolean(KEY_DOWNLOAD_UNMETERED, defaults.downloadUnmeteredOnly),
            storageLimitGb = prefs.getInt(KEY_STORAGE_LIMIT, 0).takeIf { it > 0 },
            deletePlayedAfterDays = prefs.getInt(KEY_DELETE_PLAYED, 0).takeIf { it > 0 },
        )
    }

    private companion object {
        const val KEY_REFRESH_HOURS = "refreshHours"
        const val KEY_REFRESH_UNMETERED = "refreshUnmeteredOnly"
        const val KEY_DOWNLOAD_UNMETERED = "downloadUnmeteredOnly"
        const val KEY_STORAGE_LIMIT = "storageLimitGb"
        const val KEY_DELETE_PLAYED = "deletePlayedAfterDays"
    }
}
