package io.github.igarashitm.shadowcast.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Keeps the [RetranscribeQueue] in SharedPreferences, so it survives the app being closed. */
class RetranscribeStore(context: Context) {
    private val prefs = context.getSharedPreferences("retranscribe", Context.MODE_PRIVATE)
    private val _queue = MutableStateFlow(read())
    val queue: StateFlow<RetranscribeQueue> = _queue.asStateFlow()
    val current: RetranscribeQueue get() = _queue.value

    fun update(change: (RetranscribeQueue) -> RetranscribeQueue) {
        _queue.update(change)
        val next = _queue.value
        prefs.edit {
            putString(KEY_PENDING, next.pending.joinToString("\n"))
            putString(KEY_STARTED, next.started.joinToString("\n"))
        }
    }

    private fun read() = RetranscribeQueue(ids(KEY_PENDING), ids(KEY_STARTED))

    private fun ids(key: String): List<String> = prefs.getString(key, null).orEmpty().lines().filter { it.isNotBlank() }

    private companion object {
        const val KEY_PENDING = "pending"
        const val KEY_STARTED = "started"
    }
}
