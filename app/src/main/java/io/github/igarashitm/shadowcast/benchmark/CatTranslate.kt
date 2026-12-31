package io.github.igarashitm.shadowcast.benchmark

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File

/**
 * CAT-Translate 0.8B on LiteRT-LM, English to Japanese (#93): each sentence is a conversation of its
 * own, decoded greedily. The chat template and the tokenizer are in the model file, which has to
 * embed the model's original tokenizer.json: converters save it as BPE, and the model then
 * misspells words and leaves English untranslated.
 */
class CatTranslate(model: File) : AutoCloseable {
    private val engine = Engine(
        EngineConfig(
            modelPath = model.path,
            backend = Backend.CPU(THREADS),
            maxNumTokens = MAX_TOKENS,
            // Next to the model, so deleting the model deletes the runtime's cache of its weights too.
            cacheDir = model.parentFile?.path,
        ),
    )

    init {
        try {
            engine.initialize()
        } catch (e: Exception) {
            engine.close()
            throw e
        }
    }

    /** Blocking: a second or so per sentence. */
    fun translate(text: String): String {
        val config = ConversationConfig(
            samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
            maxOutputToken = MAX_OUTPUT_TOKENS,
        )
        return engine.createConversation(config).use { conversation ->
            conversation.sendMessage(PROMPT + text).contents.contents
                .filterIsInstance<Content.Text>().joinToString("") { it.text }.trim()
        }
    }

    override fun close() = engine.close()

    companion object {
        /** The fast cores of the TB336FU, where more threads didn't help (#93). */
        const val THREADS = 2
        private const val MAX_TOKENS = 1_024
        private const val MAX_OUTPUT_TOKENS = 320

        /** The model card's instruction, before the text. */
        private const val PROMPT = "Translate the following English text into Japanese.\n\n"
    }
}
