package io.github.igarashitm.shadowcast.download

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Downloads one audio file, resumable: bytes go to `<target>.part`, and a later attempt asks the
 * server for the rest with a Range request. Servers that ignore Range simply send everything again.
 * The finished file is renamed into place, so [target] only ever exists complete.
 *
 * [freeBytes] reports the space available in a folder (on Android, including cache the system can
 * clear); it is a parameter so this class stays free of Android APIs.
 */
class AudioDownloader(private val client: OkHttpClient, private val freeBytes: (File) -> Long) {
    /** Bytes so far and total (null when the server doesn't say). */
    fun interface Progress {
        suspend fun onProgress(downloaded: Long, total: Long?)
    }

    suspend fun download(url: String, target: File, minFreeBytes: Long = 0, progress: Progress) =
        withContext(Dispatchers.IO) { transfer(url, target, minFreeBytes, progress) }

    private suspend fun transfer(url: String, target: File, minFreeBytes: Long, progress: Progress) {
        val part = partFile(target)
        target.parentFile?.mkdirs()
        val existing = if (part.exists()) part.length() else 0L
        val request = Request.Builder().url(url).apply { if (existing > 0) header("Range", "bytes=$existing-") }.build()
        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw DownloadException(DownloadError.CantConnect, e)
        }
        response.use {
            val resuming = response.code == 206 && existing > 0
            when {
                response.code == 416 && existing > 0 -> {
                    part.delete()
                    throw DownloadException(DownloadError.StartOver)
                }

                response.code in 500..599 || response.code == 429 ->
                    throw DownloadException(DownloadError.ServerBusy(response.code))

                !response.isSuccessful -> throw DownloadException(DownloadError.Gone(response.code))
            }
            val body = response.body
            val remaining = body.contentLength().takeIf { it >= 0 }
            val total = remaining?.let { if (resuming) existing + it else it }
            val free = target.parentFile?.let(freeBytes) ?: Long.MAX_VALUE
            if (remaining != null && free - remaining < minFreeBytes) {
                throw DownloadException(DownloadError.NoSpace(remaining, minFreeBytes))
            }
            var downloaded = if (resuming) existing else 0L
            progress.onProgress(downloaded, total)
            try {
                FileOutputStream(part, resuming).use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            downloaded += n
                            progress.onProgress(downloaded, total)
                        }
                    }
                }
            } catch (e: IOException) {
                throw DownloadException(DownloadError.Interrupted, e)
            }
            if (total != null && downloaded < total) {
                throw DownloadException(DownloadError.StoppedEarly)
            }
            if (downloaded == 0L) {
                part.delete()
                throw DownloadException(DownloadError.Empty)
            }
            target.delete()
            if (!part.renameTo(target)) throw DownloadException(DownloadError.CantSave)
        }
    }

    companion object {
        fun partFile(target: File) = File(target.path + ".part")
    }
}
