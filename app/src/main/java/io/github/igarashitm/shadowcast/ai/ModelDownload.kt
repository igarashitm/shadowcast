package io.github.igarashitm.shadowcast.ai

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import io.github.igarashitm.shadowcast.debug.DebugLog
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Waits for an ML Kit GenAI model download to finish.
 *
 * The download flow can't be trusted to report completion: on a Pixel 11 the Prompt API's flow never
 * emitted DownloadCompleted although the model became available, so the UI waited forever. Poll the
 * feature status alongside it and finish as soon as either says the model is ready.
 *
 * Returns null when the model is ready, or a reason when the download failed.
 */
suspend fun awaitModelDownload(
    tag: String,
    download: Flow<DownloadStatus>,
    checkStatus: suspend () -> Int,
    pollMs: Long = 2_000,
): String? = coroutineScope {
    var failure: String? = null
    var completed = false
    val downloader = launch {
        download.collect { s ->
            when (s) {
                is DownloadStatus.DownloadCompleted -> completed = true
                is DownloadStatus.DownloadFailed -> failure = s.toString()
                is DownloadStatus.DownloadProgress -> Unit
                else -> DebugLog.i(tag, "Download: $s")
            }
        }
    }
    while (!completed && failure == null) {
        delay(pollMs)
        val status = runCatching { checkStatus() }.getOrNull()
        if (status == FeatureStatus.AVAILABLE) {
            DebugLog.i(tag, "Model available (status check)")
            break
        }
        if (!downloader.isActive && !completed && failure == null) {
            failure = "Download ended without completing (status $status)"
        }
    }
    downloader.cancel()
    failure?.also { DebugLog.w(tag, "Model download failed: $it") }
}
