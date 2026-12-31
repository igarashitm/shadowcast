package io.github.igarashitm.shadowcast.asr

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.core.content.edit
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.debug.Logger
import io.github.igarashitm.shadowcast.settings.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The app's Parakeet state (#40), shared by the player and Settings: which model is chosen and
 * installed, what speaks against the larger one on this device, downloads, measured speeds and the crash
 * fallback. Glue over [ModelAdvisor], [CrashGuard] and [EngineChoice], which hold the logic.
 */
class ParakeetSetup(
    private val context: Context,
    private val models: AsrModelStore,
    private val settings: AppSettings,
    private val scope: CoroutineScope,
) {
    private val prefs = context.getSharedPreferences("asr", Context.MODE_PRIVATE)
    private val guard = CrashGuard(
        object : MarkStore {
            override fun getString(key: String) = prefs.getString(key, null)

            override fun putString(key: String, value: String?) = prefs.edit(commit = true) { putString(key, value) }

            override fun getInt(key: String) = prefs.getInt(key, 0)

            override fun putInt(key: String, value: Int) = prefs.edit(commit = true) { putInt(key, value) }
        },
        Logger.debugLog(TAG),
    )
    val engine = ParakeetEngine(models, guard, scope)

    private val _notice = MutableStateFlow<FallBack?>(null)

    /** The model was switched after crashes, to say once (worded by the player, #64). */
    val notice: StateFlow<FallBack?> = _notice.asStateFlow()

    /** Shadowcast stopped twice while transcribing with [from], so it now uses [to]. */
    data class FallBack(val from: AsrModel, val to: AsrModel)

    init {
        guard.forgetUncheckedCounts()
        guard.checkPreviousRun(previousExits())
        fallBackAfterCrashes()
    }

    /**
     * Why recent processes of this app ended, newest first, from Android's records (API 30+),
     * with memory figures in the description so the log shows whether a model ran out of memory.
     */
    private fun previousExits(): List<ProcessExit> = runCatching {
        val manager = context.getSystemService(ActivityManager::class.java)
        manager.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS).map { info ->
            ProcessExit(
                kind = when (info.reason) {
                    ApplicationExitInfo.REASON_CRASH -> ProcessExit.Kind.CRASH
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> ProcessExit.Kind.NATIVE_CRASH
                    ApplicationExitInfo.REASON_ANR -> ProcessExit.Kind.ANR
                    ApplicationExitInfo.REASON_LOW_MEMORY -> ProcessExit.Kind.LOW_MEMORY
                    ApplicationExitInfo.REASON_SIGNALED -> ProcessExit.Kind.SIGNALED
                    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> ProcessExit.Kind.EXCESSIVE_RESOURCE_USE
                    else -> ProcessExit.Kind.OTHER
                },
                timestampMs = info.timestamp,
                foreground = info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE,
                description = "reason ${info.reason}, status ${info.status}, importance ${info.importance}, " +
                    "pss ${info.pss} kB, rss ${info.rss} kB, ${info.description.orEmpty()}",
            )
        }
    }.onFailure { DebugLog.w(TAG, "Couldn't read why the previous process ended", it) }.getOrDefault(emptyList())

    val chosen: AsrModel? get() = AsrModels.of(settings.current.parakeetModel)

    /** The model Parakeet transcribes with, or null when none is downloaded. */
    fun installed(): AsrModel? = EngineChoice.installed(chosen, models::isDownloaded)

    /** What speaks against High accuracy on this device, or null; logs what that was based on. */
    fun highAccuracyCaution(): ModelAdvisor.Caution? {
        val memory = ActivityManager.MemoryInfo().also {
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)
        }
        val small = measured(AsrModels.PARAKEET_SMALL)
        val large = measured(AsrModels.PARAKEET_LARGE)
        val caution = ModelAdvisor.caution(memory.totalMem, small, large)
        DebugLog.i(
            TAG,
            "Recommend ${ModelAdvisor.RECOMMENDED.name}, caution about 0.6B: ${caution ?: "none"}; " +
                "totalMem ${memory.totalMem} bytes, measured RTF 110M $small, 0.6B $large",
        )
        return caution
    }

    /** Saves the real-time factor [model] just ran at, for the next [highAccuracyCaution]. */
    fun recordSpeed(model: AsrModel, rtf: Double) {
        prefs.edit { putFloat(speedKey(model), rtf.toFloat()) }
        DebugLog.i(TAG, "Measured ${model.name} at RTF %.2f".format(rtf))
    }

    private fun measured(model: AsrModel): Double? = prefs.getFloat(speedKey(model), -1f).takeIf { it >= 0 }?.toDouble()

    /** Chooses [model] for transcription and downloads it if needed. */
    fun choose(model: AsrModel) {
        guard.reset(model)
        settings.update { it.copy(parakeetModel = model.id, askedParakeetModel = true) }
        DebugLog.i(TAG, "Chose ${model.name}")
        download(model)
    }

    fun download(model: AsrModel) {
        if (models.isDownloaded(model)) return
        scope.launch {
            try {
                models.download(model)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w(TAG, "Downloading ${model.name} failed", e)
            }
        }
    }

    fun delete(model: AsrModel) = models.delete(model)

    /** The first-use prompt was dismissed: keep ML Kit, and say where to change it. */
    fun decline() {
        settings.update { it.copy(askedParakeetModel = true) }
        DebugLog.i(TAG, "Declined a Parakeet model for now")
    }

    fun dismissNotice() {
        _notice.value = null
    }

    private fun fallBackAfterCrashes() {
        val model = chosen ?: return
        val instead = guard.fallBack(model) ?: return
        settings.update { it.copy(parakeetModel = instead.id) }
        DebugLog.w(TAG, "Switched from ${model.name} to ${instead.name} after the app stopped twice while using it")
        _notice.value = FallBack(model, instead)
        download(instead)
    }

    private fun speedKey(model: AsrModel) = "rtf.${model.id}"

    private companion object {
        const val TAG = "Asr"
        const val MAX_EXITS = 5
    }
}
