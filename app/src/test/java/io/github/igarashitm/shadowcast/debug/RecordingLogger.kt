package io.github.igarashitm.shadowcast.debug

class RecordingLogger : Logger {
    val lines = mutableListOf<String>()

    override fun i(message: String) {
        lines += "I $message"
    }

    override fun w(message: String, error: Throwable?) {
        lines += "W $message"
    }
}
