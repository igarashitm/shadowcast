package io.github.igarashitm.shadowcast.debug

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-app log so problems on a device can be copied and shared without adb/logcat.
 * Keeps the most recent [MAX_LINES] entries in memory; everything also goes to logcat.
 */
object DebugLog {
    private const val MAX_LINES = 2_000
    private const val PREFS = "debug"
    private const val KEY_ENABLED = "enabled"

    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    private val _enabled = MutableStateFlow(false)

    /** Debug mode: shows live diagnostics on the player screen. Logging itself is always on. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun init(context: Context) {
        _enabled.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)
        i("App", "Started. ${deviceInfo(context)}")
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        _enabled.value = enabled
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY_ENABLED, enabled) }
    }

    fun i(tag: String, message: String) = add("I", tag, message, null)

    fun w(tag: String, message: String, error: Throwable? = null) = add("W", tag, message, error)

    fun e(tag: String, message: String, error: Throwable? = null) = add("E", tag, message, error)

    fun clear() {
        _lines.value = emptyList()
    }

    fun text(): String = _lines.value.joinToString("\n")

    fun deviceInfo(context: Context): String {
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull()
        return "Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), " +
            "Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}, " +
            "SoC: ${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}, app $version"
    }

    private fun add(level: String, tag: String, message: String, error: Throwable?) {
        when (level) {
            "E" -> Log.e(tag, message, error)
            "W" -> Log.w(tag, message, error)
            else -> Log.i(tag, message)
        }
        val suffix = error?.let { "\n    " + Log.getStackTraceString(it).lines().take(12).joinToString("\n    ") } ?: ""
        val line = "${synchronized(timeFormat) { timeFormat.format(Date()) }} $level/$tag: $message$suffix"
        _lines.update { (it + line).takeLast(MAX_LINES) }
    }
}
