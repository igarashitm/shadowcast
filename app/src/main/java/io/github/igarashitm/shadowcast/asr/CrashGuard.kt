package io.github.igarashitm.shadowcast.asr

import io.github.igarashitm.shadowcast.debug.Logger

/** Small persistent values for [CrashGuard]; SharedPreferences on a device, a map in tests. */
interface MarkStore {
    fun getString(key: String): String?

    fun putString(key: String, value: String?)

    fun getInt(key: String): Int

    fun putInt(key: String, value: Int)
}

/**
 * Keeps a model that brings the app down from doing it again (#40). Android ends a process that
 * runs out of memory without an exception to catch, so a marker naming the model is saved before
 * it loads and cleared when it is released. A marker found at the next start means the process
 * died with the model in memory. Twice for the 0.6B model, and [fallBack] says to switch to the
 * 110M one, which sticks until the user picks the larger model again ([reset]).
 */
class CrashGuard(private val marks: MarkStore, private val log: Logger) {
    /** Counts a model left marked by the previous process; call once at start. */
    fun checkPreviousRun() {
        val id = marks.getString(KEY_RUNNING) ?: return
        val crashes = marks.getInt(crashKey(id)) + 1
        marks.putInt(crashKey(id), crashes)
        marks.putString(KEY_RUNNING, null)
        log.w("The app stopped while $id was loaded or running ($crashes time${if (crashes == 1) "" else "s"})")
    }

    fun loading(model: AsrModel) = marks.putString(KEY_RUNNING, model.id)

    fun released() = marks.putString(KEY_RUNNING, null)

    /** The model to use instead of [model] after it crashed too often, or null to keep it. */
    fun fallBack(model: AsrModel): AsrModel? =
        AsrModels.PARAKEET_SMALL.takeIf { model != it && marks.getInt(crashKey(model.id)) >= MAX_CRASHES }

    /** Forgets [model]'s crashes, when the user chooses it again. */
    fun reset(model: AsrModel) = marks.putInt(crashKey(model.id), 0)

    private fun crashKey(id: String) = "crashes.$id"

    companion object {
        const val MAX_CRASHES = 2
        private const val KEY_RUNNING = "running"
    }
}
