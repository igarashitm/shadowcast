package io.github.igarashitm.shadowcast.debug

import java.io.File

/**
 * The debug log on disk, so a device report isn't cut off when Android ends the process: entries
 * are appended to [CURRENT] in [dir], which becomes [PREVIOUS] once it would pass [maxBytes], so the
 * log never takes more than twice that. An entry may span lines (a stack trace's lines start with
 * spaces); [tail] reads them back whole. Not thread-safe: [DebugLog] calls it from one thread.
 */
class RollingLog(private val dir: File, private val maxBytes: Long = MAX_BYTES) {
    private val current = File(dir, CURRENT)
    private val previous = File(dir, PREVIOUS)

    fun append(entry: String) {
        dir.mkdirs()
        val bytes = (entry + "\n").toByteArray()
        if (current.exists() && current.length() + bytes.size > maxBytes) {
            previous.delete()
            current.renameTo(previous)
        }
        current.appendBytes(bytes)
    }

    /** The last [count] entries, oldest first. */
    fun tail(count: Int): List<String> {
        val entries = mutableListOf<String>()
        for (file in listOf(previous, current)) {
            if (!file.exists()) continue
            for (line in file.readLines()) {
                if (line.startsWith(CONTINUATION) && entries.isNotEmpty()) {
                    entries[entries.lastIndex] = entries.last() + "\n" + line
                } else if (line.isNotEmpty()) {
                    entries += line
                }
            }
        }
        return entries.takeLast(count)
    }

    fun delete() {
        current.delete()
        previous.delete()
    }

    companion object {
        /** The folder in the app's files, which backups leave out (data_extraction_rules.xml). */
        const val FOLDER = "debug-log"
        const val MAX_BYTES = 256L * 1024
        private const val CURRENT = "debug.log"
        private const val PREVIOUS = "debug.1.log"
        private const val CONTINUATION = " "
    }
}
