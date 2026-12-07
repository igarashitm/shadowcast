package io.github.igarashitm.shadowcast.debug

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-app log so problems on a device can be copied and shared without adb/logcat.
 * Keeps the most recent [MAX_LINES] entries in memory; everything also goes to logcat.
 *
 * Entries are also saved in the app's own storage ([RollingLog], at most 512 KB, left out of
 * backups), appended on one background thread, so a report survives Android ending the process:
 * the next start shows the last [MAX_LINES] saved entries under a "previous process" marker
 * ([withPrevious]). Clear deletes the saved log too.
 */
object DebugLog {
    private const val MAX_LINES = 2_000
    private const val PREFS = "debug"
    private const val KEY_ENABLED = "enabled"

    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    private val _enabled = MutableStateFlow(false)

    private val writer = Executors.newSingleThreadExecutor { Thread(it, "DebugLog").apply { isDaemon = true } }

    @Volatile
    private var file: RollingLog? = null

    const val PREVIOUS_MARKER = "──── Previous process (saved log) ────"
    const val CURRENT_MARKER = "──── This process ────"

    /** The saved entries of an earlier process, under markers, before this process's [current] ones. */
    fun withPrevious(previous: List<String>, current: List<String>): List<String> =
        if (previous.isEmpty()) current else listOf(PREVIOUS_MARKER) + previous + CURRENT_MARKER + current

    /** Debug mode: shows live diagnostics on the player screen. Logging itself is always on. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    /**
     * Starts the log for this process, once (the application does, so a process started by the
     * playback service or a worker logs too): loads the saved log and saves from here on.
     */
    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        _enabled.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)
        val log = RollingLog(File(context.filesDir, RollingLog.FOLDER))
        val previous = runCatching { log.tail(MAX_LINES) }.getOrDefault(emptyList())
        val early = _lines.value
        _lines.update { withPrevious(previous, it).takeLast(MAX_LINES) }
        file = log
        writer.execute { runCatching { for (line in early) log.append(line) } }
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
        file?.let { log -> writer.execute { log.delete() } }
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
        file?.let { log -> writer.execute { runCatching { log.append(line) } } }
    }
}
