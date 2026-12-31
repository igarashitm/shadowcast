package io.github.igarashitm.shadowcast.lookup

import kotlinx.coroutines.flow.Flow

/** The on-device text model used for lookups, behind an interface so [Explainer] runs in JVM tests. */
interface LanguageModel {
    suspend fun availability(): Availability

    /** Downloads the model; returns null when it is ready, or why the download failed. */
    suspend fun download(): String?

    /** Streams the answer to [prompt] as it grows; each item is the next chunk of text. */
    fun generate(prompt: String): Flow<String>

    /**
     * Runs [block], which makes up one answer from one or more prompts through the function it is
     * given, like [generate]. A model that takes memory from others keeps it until [block] ends, in
     * any way, so nothing gets in between the prompts.
     */
    suspend fun answering(block: suspend (generate: (String) -> Flow<String>) -> Unit) = block(::generate)

    /** A downloaded on-device model's own name (e.g. "Gemma 4 E2B"), shown as it is; null for Gemini Nano. */
    val modelName: String? get() = null

    /** How a downloaded model's answer reaches a lookup language other than English; Gemini Nano's is given to [Explainer.explain]. */
    val answerPath: AnswerPath get() = AnswerPath.ENGLISH_ML_KIT

    enum class Availability { AVAILABLE, DOWNLOADABLE, UNAVAILABLE }
}
