package io.github.igarashitm.shadowcast.asr

import io.github.igarashitm.shadowcast.debug.Logger

/** Small persistent values for [CrashGuard]; SharedPreferences on a device, a map in tests. */
interface MarkStore {
    fun getString(key: String): String?

    fun putString(key: String, value: String?)

    fun getInt(key: String): Int

    fun putInt(key: String, value: Int)
}

/** Why a previous process ended, from Android's records (`ApplicationExitInfo`), in the terms [CrashGuard] needs. */
data class ProcessExit(
    val kind: Kind,
    val timestampMs: Long,
    /** The app was on screen or playing in the foreground when it ended. */
    val foreground: Boolean,
    val description: String,
) {
    enum class Kind {
        CRASH,
        NATIVE_CRASH,
        ANR,
        LOW_MEMORY,
        SIGNALED,
        EXCESSIVE_RESOURCE_USE,

        /** Swiped away, force-stopped, updated, or another reason that says nothing about the model. */
        OTHER,
    }
}

/**
 * Keeps a model that brings the app down from doing it again (#40). Android ends a process that
 * runs out of memory without an exception to catch, so a marker naming the model (and when it
 * was set) is saved before it loads and cleared when it is released. A marker found at the next
 * start means the process ended with the model in memory, but not why.
 *
 * On the TB336FU this switched 0.6B to 110M after ordinary ends (a swipe, an update, Android
 * closing the app in the background) counted as crashes. So the next start asks Android why the
 * process ended ([checkPreviousRun] with its exit records) and counts only failures: crashes,
 * native crashes and ANRs always, and memory kills, signals or excessive resource use only while
 * the app was in the foreground, where they point at the model. Ends without a record after the
 * marker aren't counted. Two counted failures with the 0.6B model and [fallBack] says to switch
 * to the 110M one, which sticks until the user picks the larger model again ([reset]).
 */
class CrashGuard(
    private val marks: MarkStore,
    private val log: Logger,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /**
     * Counts a model left marked by the previous process if [exits] (newest first) say it failed;
     * call once at start. Every exit since the marker is logged.
     */
    fun checkPreviousRun(exits: List<ProcessExit>) {
        val marker = marks.getString(KEY_RUNNING) ?: return
        marks.putString(KEY_RUNNING, null)
        val id = marker.substringBefore('@')
        val since = marker.substringAfter('@', "0").toLongOrNull() ?: 0L
        val relevant = exits.filter { it.timestampMs >= since }
        for (exit in relevant) {
            log.i(
                "Previous process ended with $id loaded: ${exit.kind} at ${exit.timestampMs}, " +
                    "foreground=${exit.foreground}, ${exit.description}",
            )
        }
        val last = relevant.maxByOrNull { it.timestampMs }
        if (last == null || !failed(last)) {
            log.i("Not counted as a failure of $id: ${last?.kind ?: "no exit record"}")
            return
        }
        val crashes = marks.getInt(crashKey(id)) + 1
        marks.putInt(crashKey(id), crashes)
        val times = if (crashes == 1) "1 time" else "$crashes times"
        log.w("The app failed while $id was loaded or running ($times): ${last.kind}")
    }

    /** Forgets counts made before exit reasons were checked; call once at start. */
    fun forgetUncheckedCounts() {
        if (marks.getInt(KEY_VERSION) >= VERSION) return
        for (model in AsrModels.PARAKEET) marks.putInt(crashKey(model.id), 0)
        marks.putInt(KEY_VERSION, VERSION)
        log.i("Crash counts reset: earlier ones counted every end of the app")
    }

    fun loading(model: AsrModel) = marks.putString(KEY_RUNNING, "${model.id}@${clock()}")

    fun released() = marks.putString(KEY_RUNNING, null)

    /** The model to use instead of [model] after it crashed too often, or null to keep it. */
    fun fallBack(model: AsrModel): AsrModel? =
        AsrModels.PARAKEET_SMALL.takeIf { model != it && marks.getInt(crashKey(model.id)) >= MAX_CRASHES }

    /** Forgets [model]'s crashes, when the user chooses it again. */
    fun reset(model: AsrModel) = marks.putInt(crashKey(model.id), 0)

    private fun failed(exit: ProcessExit): Boolean = when (exit.kind) {
        ProcessExit.Kind.CRASH, ProcessExit.Kind.NATIVE_CRASH, ProcessExit.Kind.ANR -> true

        ProcessExit.Kind.LOW_MEMORY,
        ProcessExit.Kind.SIGNALED,
        ProcessExit.Kind.EXCESSIVE_RESOURCE_USE,
        -> exit.foreground

        ProcessExit.Kind.OTHER -> false
    }

    private fun crashKey(id: String) = "crashes.$id"

    companion object {
        const val MAX_CRASHES = 2
        private const val KEY_RUNNING = "running"
        private const val KEY_VERSION = "guardVersion"
        private const val VERSION = 2
    }
}
