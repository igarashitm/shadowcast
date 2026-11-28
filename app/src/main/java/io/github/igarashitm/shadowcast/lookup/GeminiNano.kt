package io.github.igarashitm.shadowcast.lookup

import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import io.github.igarashitm.shadowcast.ai.awaitModelDownload
import io.github.igarashitm.shadowcast.debug.DebugLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Gemini Nano through the ML Kit Prompt API. */
class GeminiNano : LanguageModel {
    private val model by lazy { Generation.getClient() }

    override suspend fun availability(): LanguageModel.Availability {
        val status = model.checkStatus()
        DebugLog.i(TAG, "Gemini Nano status $status")
        return when (status) {
            FeatureStatus.AVAILABLE -> LanguageModel.Availability.AVAILABLE
            FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> LanguageModel.Availability.DOWNLOADABLE
            else -> LanguageModel.Availability.UNAVAILABLE
        }
    }

    override suspend fun download(): String? = awaitModelDownload(TAG, model.download(), { model.checkStatus() })

    override fun generate(prompt: String): Flow<String> {
        val request = generateContentRequest(TextPart(prompt)) {
            temperature = 0.2f
            topK = 10
            maxOutputTokens = 256
        }
        return model.generateContentStream(request).map { it.candidates[0].text }
    }

    private companion object {
        const val TAG = "Explainer"
    }
}
