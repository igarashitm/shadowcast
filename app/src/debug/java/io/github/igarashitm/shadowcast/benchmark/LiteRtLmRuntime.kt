package io.github.igarashitm.shadowcast.benchmark

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Google's LiteRT-LM (Apache-2.0), chosen for the benchmark in #43: one Maven dependency with a
 * Kotlin API and CPU and GPU backends, no NDK build. Each lookup is a fresh conversation, as a real
 * lookup would be. Thinking is off (Qwen3 would otherwise reason at length before answering), and
 * sampling follows Qwen's suggested settings for non-thinking answers.
 */
class LiteRtLmRuntime : LlmRuntime {
    override val name = "LiteRT-LM"

    override fun load(model: File, cacheDir: File, gpu: Boolean): LoadedLlm {
        val engine = Engine(
            EngineConfig(
                modelPath = model.path,
                backend = if (gpu) Backend.GPU() else Backend.CPU(),
                maxNumTokens = MAX_TOKENS,
                cacheDir = cacheDir.path,
            ),
        )
        try {
            engine.initialize()
        } catch (e: Exception) {
            engine.close()
            throw e
        }
        return object : LoadedLlm {
            override fun answer(prompt: String): Flow<String> = flow {
                engine.createConversation(
                    ConversationConfig(
                        samplerConfig = SamplerConfig(topK = 20, topP = 0.8, temperature = 0.7),
                        maxOutputToken = MAX_ANSWER_TOKENS,
                        thinkingConfig = ThinkingConfig(enableThinking = false),
                    ),
                ).use { conversation ->
                    conversation.sendMessageAsync(prompt).collect { message ->
                        val text = message.contents.contents.filterIsInstance<Content.Text>().joinToString("") {
                            it.text
                        }
                        if (text.isNotEmpty()) emit(text)
                    }
                }
            }

            override fun close() = engine.close()
        }
    }

    private companion object {
        const val MAX_TOKENS = 1_536
        const val MAX_ANSWER_TOKENS = 320
    }
}
