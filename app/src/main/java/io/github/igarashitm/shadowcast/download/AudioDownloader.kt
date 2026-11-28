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
 * A download failed. [retryable] errors (network trouble, server errors) are worth retrying later;
 * the others need the user to do something. The message is shown to the user.
 */
class DownloadException(message: String, val retryable: Boolean, cause: Throwable? = null) :
    IOException(message, cause)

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
            throw DownloadException(
                "Couldn't connect to download the episode. It will retry when the connection is back.",
                retryable = true,
                cause = e,
            )
        }
        response.use {
            val resuming = response.code == 206 && existing > 0
            when {
                response.code == 416 && existing > 0 -> {
                    part.delete()
                    throw DownloadException("The download had to start over.", retryable = true)
                }

                response.code in 500..599 || response.code == 429 ->
                    throw DownloadException(
                        "The podcast's server answered ${response.code}. It will retry later.",
                        true,
                    )

                !response.isSuccessful -> throw DownloadException(
                    "The podcast's server answered ${response.code}; the episode may have been removed.",
                    retryable = false,
                )
            }
            val body = response.body
            val remaining = body.contentLength().takeIf { it >= 0 }
            val total = remaining?.let { if (resuming) existing + it else it }
            val free = target.parentFile?.let(freeBytes) ?: Long.MAX_VALUE
            if (remaining != null && free - remaining < minFreeBytes) {
                throw DownloadException(
                    "Not enough free space: the episode needs ${remaining / MB} MB, " +
                        "plus ${minFreeBytes / MB} MB kept free.",
                    retryable = false,
                )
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
                throw DownloadException("The download was interrupted. It will continue where it stopped.", true, e)
            }
            if (total != null && downloaded < total) {
                throw DownloadException("The download stopped early. It will continue where it stopped.", true)
            }
            if (downloaded == 0L) {
                part.delete()
                throw DownloadException("The server sent an empty file.", retryable = false)
            }
            target.delete()
            if (!part.renameTo(target)) throw DownloadException("Couldn't save the downloaded file.", retryable = false)
        }
    }

    companion object {
        private const val MB = 1024 * 1024

        fun partFile(target: File) = File(target.path + ".part")
    }
}
