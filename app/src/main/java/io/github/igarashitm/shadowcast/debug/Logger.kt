package io.github.igarashitm.shadowcast.debug

/**
 * Log sink for plain-Kotlin logic, so it can be unit tested without Android's `Log`. On a device it
 * is [DebugLog] with a fixed tag; tests record the lines to check what was logged.
 */
interface Logger {
    fun i(message: String)

    fun w(message: String, error: Throwable? = null)

    companion object {
        fun debugLog(tag: String): Logger = object : Logger {
            override fun i(message: String) = DebugLog.i(tag, message)

            override fun w(message: String, error: Throwable?) = DebugLog.w(tag, message, error)
        }
    }
}
