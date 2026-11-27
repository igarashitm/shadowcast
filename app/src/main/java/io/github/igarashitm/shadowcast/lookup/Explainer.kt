package io.github.igarashitm.shadowcast.lookup

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.debug.DebugLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile

sealed interface ExplainUpdate {
    data object DownloadingModel : ExplainUpdate

    /** The explanation so far; grows as the model streams tokens. */
    data class Text(val text: String) : ExplainUpdate
    data class Unavailable(val reason: String) : ExplainUpdate
}

/**
 * Explains a selected word or idiom in the context of its sentence, using Gemini Nano on-device.
 * Shares the model with transcription through [gate]; retries a few times when AICore is busy.
 */
class Explainer(private val gate: ModelGate) {
    private val model by lazy { Generation.getClient() }

    fun explain(expression: String, context: String): Flow<ExplainUpdate> = flow {
        val status = model.checkStatus()
        DebugLog.i("Explainer", "Gemini Nano status $status for \"$expression\"")
        when (status) {
            FeatureStatus.AVAILABLE -> Unit

            FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> {
                emit(ExplainUpdate.DownloadingModel)
                var failed: String? = null
                model.download()
                    .transformWhile { s ->
                        emit(s)
                        s !is DownloadStatus.DownloadCompleted && s !is DownloadStatus.DownloadFailed
                    }
                    .collect { s -> if (s is DownloadStatus.DownloadFailed) failed = s.toString() }
                if (failed != null) {
                    emit(ExplainUpdate.Unavailable("Gemini Nano download failed. Check your connection and try again."))
                    return@flow
                }
            }

            else -> {
                emit(
                    ExplainUpdate.Unavailable(
                        "Word lookup uses Gemini Nano, which isn't available on this device (status $status).",
                    ),
                )
                return@flow
            }
        }

        val request = generateContentRequest(TextPart(LookupPrompt.build(expression, context))) {
            temperature = 0.2f
            topK = 10
            maxOutputTokens = 256
        }
        val started = System.currentTimeMillis()
        for (attempt in 1..MAX_ATTEMPTS) {
            val text = StringBuilder()
            try {
                gate.withModel {
                    model.generateContentStream(request).collect { chunk ->
                        text.append(chunk.candidates[0].text)
                        emit(ExplainUpdate.Text(text.toString()))
                    }
                }
                DebugLog.i("Explainer", "Answered in ${System.currentTimeMillis() - started} ms, ${text.length} chars")
                return@flow
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!ModelGate.isBusy(e)) throw e
                DebugLog.w("Explainer", "Gemini Nano busy (attempt $attempt of $MAX_ATTEMPTS)")
                if (attempt < MAX_ATTEMPTS) delay(BUSY_RETRY_MS)
            }
        }
        emit(
            ExplainUpdate.Unavailable(
                "Gemini Nano is busy right now, probably with another app. Try again in a moment.",
            ),
        )
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val BUSY_RETRY_MS = 1_500L
    }
}
