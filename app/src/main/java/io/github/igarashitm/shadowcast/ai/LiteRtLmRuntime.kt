package io.github.igarashitm.shadowcast.ai

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Google's LiteRT-LM (Apache-2.0), chosen in #43: one Maven dependency with a Kotlin API and CPU and
 * GPU backends, no NDK build. Lookups and the debug benchmark both use it. Each lookup is a fresh
 * conversation. Thinking is off (Qwen3 would otherwise reason at length before answering), and
 * sampling follows Qwen's suggested settings for non-thinking answers. Answers stream through
 * [nativeGeneration] off the main thread, so a cancelled lookup stops generating before its
 * conversation is freed.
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
                val conversation = engine.createConversation(
                    ConversationConfig(
                        samplerConfig = SamplerConfig(topK = 20, topP = 0.8, temperature = 0.7),
                        maxOutputToken = MAX_ANSWER_TOKENS,
                        thinkingConfig = ThinkingConfig(enableThinking = false),
                    ),
                )
                val generation = nativeGeneration(
                    start = { callback -> conversation.sendMessageAsync(prompt, callback.forLiteRt()) },
                    cancel = conversation::cancelProcess,
                    close = conversation::close,
                )
                try {
                    emitAll(generation)
                } finally {
                    if (conversation.isAlive) conversation.close()
                }
            }.flowOn(Dispatchers.Default)

            override fun close() = engine.close()
        }
    }

    private fun GenerationCallback.forLiteRt() = object : MessageCallback {
        override fun onMessage(message: Message) {
            val text = message.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
            if (text.isNotEmpty()) text(text)
        }

        override fun onDone() = done()

        override fun onError(throwable: Throwable) = failed(throwable)
    }

    private companion object {
        const val MAX_TOKENS = 1_536
        const val MAX_ANSWER_TOKENS = 320
    }
}
