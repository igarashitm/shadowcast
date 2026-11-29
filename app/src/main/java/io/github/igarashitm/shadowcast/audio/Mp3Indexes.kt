package io.github.igarashitm.shadowcast.audio

import android.content.Context
import android.net.Uri
import io.github.igarashitm.shadowcast.debug.DebugLog
import java.io.FileInputStream
import java.nio.ByteBuffer

/**
 * [Mp3Index]es of recently resumed files, kept in memory so the sync's samples and transcription
 * resumes in one file scan it once (#56). Keyed by the URI and the file's size, so a re-download
 * isn't read with an old index. Glue: the logic is in [Mp3Index].
 */
object Mp3Indexes {
    private const val KEEP = 4
    private val cache = object : LinkedHashMap<String, Mp3Index?>(KEEP, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Mp3Index?>?) = size > KEEP
    }

    fun get(context: Context, uri: Uri): Mp3Index? {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
        return descriptor.use { pfd ->
            val size = pfd.statSize
            val key = "$uri|$size"
            synchronized(cache) { if (cache.containsKey(key)) return@use cache[key] }
            val started = System.currentTimeMillis()
            val index = FileInputStream(pfd.fileDescriptor).use { input ->
                val channel = input.channel
                Mp3Index.scan({ position, buffer, length ->
                    channel.read(ByteBuffer.wrap(buffer, 0, length), position)
                }, size)
            }
            DebugLog.i(
                "AudioDecoder",
                "Indexed ${index?.frames ?: 0} MP3 frames of $uri in ${System.currentTimeMillis() - started} ms" +
                    if (index == null) " (not indexable; resumes walk the frames)" else "",
            )
            synchronized(cache) { cache[key] = index }
            index
        }
    }
}
