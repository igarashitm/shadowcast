package io.github.igarashitm.shadowcast.transcript

import android.content.Context
import android.net.Uri
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.language.Languages
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.withContext

/**
 * [AudioSampler] over the app's own [Transcriber] (ML Kit today, the #40 engine later): it
 * transcribes from the requested position, with the usual retries and through the shared model
 * gate, and stops once the range is covered. A failure counts as hearing nothing there, except
 * when nothing on the device can recognize the language ([PublisherFallback.meansNoRecognizer]):
 * that is rethrown, so the sync isn't reported as a mismatch where it could never run.
 */
class TranscriberSampler(
    private val transcriber: Transcriber,
    private val audio: Uri,
    private val language: String = Languages.ENGLISH,
) : AudioSampler {
    override suspend fun words(fromMs: Long, durationMs: Long): List<TimedWord> {
        val endMs = fromMs + durationMs
        val words = mutableListOf<TimedWord>()
        try {
            transcriber.transcribe(audio, ResumePoint(fromMs, 0, 0), language = language).transformWhile { update ->
                emit(update)
                !(update is TranscriptionUpdate.Progress && update.processedMs >= endMs)
            }.collect { update ->
                if (update is TranscriptionUpdate.Segment) {
                    words +=
                        update.segment.words.map { TimedWord(it.text, it.startMs) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: TranscriptionException) {
            if (PublisherFallback.meansNoRecognizer(e.error)) throw e
            DebugLog.w("Sync", "Couldn't recognize ${fromMs / 1000}-${endMs / 1000} s", e)
        } catch (e: Exception) {
            DebugLog.w("Sync", "Couldn't recognize ${fromMs / 1000}-${endMs / 1000} s", e)
        }
        return words
    }
}

/** Identifies an audio file for a saved sync: its size and a hash of its first megabyte. */
object AudioFileKey {
    private const val HASHED_BYTES = 1 shl 20

    suspend fun of(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val size = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            val md = MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(HASHED_BYTES)
                var read = 0
                while (read < buffer.size) {
                    val n = input.read(buffer, read, buffer.size - read)
                    if (n < 0) break
                    read += n
                }
                md.update(buffer, 0, read)
            } ?: return@runCatching null
            "$size:" + md.digest().take(12).joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }
}
