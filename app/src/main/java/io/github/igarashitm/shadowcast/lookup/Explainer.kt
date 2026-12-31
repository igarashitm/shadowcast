package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.debug.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

sealed interface ExplainUpdate {
    data object DownloadingModel : ExplainUpdate

    /** The explanation so far; grows as the model streams tokens. */
    data class Text(val text: String) : ExplainUpdate
    data class Unavailable(val reason: LookupMessage) : ExplainUpdate

    /**
     * Gemini Nano isn't answering, for [reason] (off, unavailable or failing); the on-device model
     * is. When Gemini Nano had started, what it wrote so far is void.
     */
    data class Limited(val reason: LookupMessage) : ExplainUpdate

    /** Gemini Nano is there to answer, but explains rather than picking a sense: nothing was asked. */
    data object GeminiExplains : ExplainUpdate

    /**
     * [source] is being asked now, so the card can say who it is waiting for, to answer in
     * [language]: the lookup language when the answer comes in it (an on-device model whose
     * [AnswerPath] is direct or translates itself), else [Explainer.LANGUAGE].
     */
    data class Asking(val source: LookupSource, val language: LookupLanguage = Explainer.LANGUAGE) : ExplainUpdate
}

/** Who a lookup is waiting for, for the card's loading line. */
sealed interface LookupSource {
    data object GeminiNano : LookupSource

    /** A downloaded on-device model, by its own [name]. */
    data class OnDevice(val name: String) : LookupSource

    /** The dictionary or a translation: no model is being asked. */
    data object Other : LookupSource
}

/**
 * Explains a selected word or idiom, written in a given source language, in the context of its
 * sentence, using an on-device [model].
 * Shares the model with transcription through [gate]; retries a few times when AICore is busy,
 * keeping an English answer it already has when only its translation was refused.
 *
 * Where Gemini Nano is off, unavailable or failing, [local] may give a small open model the user
 * has downloaded (#43), asked with the same dictionary-grounded prompt through the same gate.
 * Gemini Nano stays the first choice where it works. When the on-device model fails too, the lookup
 * ends there.
 *
 * Gemini Nano explains in [LANGUAGE], which its Prompt API is validated for, and the lookup
 * translates that, or in Japanese directly: `geminiPath` says which ([AnswerPath.forGemini], which a
 * debug setting overrides). How an on-device model's answer reaches `answerIn`, the lookup language,
 * is the model's own [AnswerPath], from device tests (#73): in English translated by the model
 * itself (the default), in English with ML Kit translating, or in the lookup language directly (#83).
 * For the last two the lookup checks the answer's language and translates it only when the model
 * didn't follow ([AnswerLanguage]).
 *
 * With `pickFrom`, the model doesn't explain: it picks which of the bilingual dictionary's senses
 * fits the passage ([SensePick], #85), in English, whatever the lookup language. With `geminiPicks`
 * off, only the on-device model is asked to, when it takes over from Gemini Nano.
 */
class Explainer(
    private val model: LanguageModel,
    private val gate: ModelGate,
    private val log: Logger = Logger.debugLog("Explainer"),
    private val clock: () -> Long = System::currentTimeMillis,
    private val enabled: () -> Boolean = { true },
    private val local: suspend (LookupLanguage) -> LanguageModel? = { null },
) {
    /**
     * [senses] ground the explanation: the dictionary's for the expression, or, with [sensesOf], for
     * that part of it only. With [geminiFailed], an earlier question of the same lookup found Gemini Nano failing, so it
     * isn't asked again.
     */
    fun explain(
        expression: String,
        context: String,
        about: String? = null,
        source: LookupLanguage = LookupLanguage.ENGLISH,
        answerIn: LookupLanguage? = null,
        senses: List<String> = emptyList(),
        sensesOf: String? = null,
        geminiPath: AnswerPath = AnswerPath.ENGLISH_ML_KIT,
        pickFrom: List<SensePick.Numbered>? = null,
        geminiPicks: Boolean = true,
        geminiFailed: Boolean = false,
    ): Flow<ExplainUpdate> = flow {
        log.i("Lookup \"$expression\"")
        val question = Question(expression, context, about, source, answerIn, senses, sensesOf, pickFrom)
        val limited = if (geminiFailed) {
            LookupMessage.GeminiNotResponding
        } else {
            askGemini(question, geminiPath, explains = pickFrom != null && !geminiPicks)
        }
        if (limited == null) return@flow
        val onDevice = local(source)
        if (onDevice == null) {
            emit(ExplainUpdate.Unavailable(limited))
            return@flow
        }
        log.i("${WHY[limited]}; explaining with the on-device model")
        emit(ExplainUpdate.Limited(limited))
        try {
            ask(onDevice, question, onDevice.answerPath)
        } catch (e: ModelFailure) {
            log.w("${onDevice.modelName ?: "The on-device model"} failed", e.cause)
            emit(ExplainUpdate.Unavailable(LookupMessage.OnDeviceModelFailed))
        }
    }

    /** What a lookup asks a model: the parameters of [explain]. */
    private class Question(
        val expression: String,
        val context: String,
        val about: String?,
        val source: LookupLanguage,
        val answerIn: LookupLanguage?,
        val senses: List<String>,
        val sensesOf: String?,
        val pickFrom: List<SensePick.Numbered>?,
    )

    /**
     * Asks Gemini Nano, if it's on and here. Returns null when it is done with the lookup, or why
     * the on-device model has to take over. An error other than busy isn't retried: in the device
     * report every request failed at once for over an hour, while the status stayed available.
     * With [explains], the question isn't one for Gemini Nano: it only says so, if it could answer.
     */
    private suspend fun FlowCollector<ExplainUpdate>.askGemini(
        question: Question,
        path: AnswerPath,
        explains: Boolean,
    ): LookupMessage? {
        if (!enabled()) return LookupMessage.GeminiOff
        try {
            val availability = fromModel { model.availability() }
            if (explains && availability != LanguageModel.Availability.UNAVAILABLE) {
                emit(ExplainUpdate.GeminiExplains)
                return null
            }
            when (availability) {
                LanguageModel.Availability.AVAILABLE -> Unit

                LanguageModel.Availability.DOWNLOADABLE -> {
                    emit(ExplainUpdate.DownloadingModel)
                    if (fromModel { model.download() } != null) {
                        emit(ExplainUpdate.Unavailable(LookupMessage.GeminiDownloadFailed))
                        return null
                    }
                }

                LanguageModel.Availability.UNAVAILABLE -> return LookupMessage.GeminiUnavailable
            }
            ask(model, question, path)
            return null
        } catch (e: ModelFailure) {
            log.w("Gemini Nano failed", e.cause)
            return LookupMessage.GeminiNotResponding
        }
    }

    /**
     * Streams [chosen]'s answer to [question] by way of [ownPath], trying again while it is busy.
     * Any other error of the model's is thrown as a [ModelFailure].
     */
    private suspend fun FlowCollector<ExplainUpdate>.ask(
        chosen: LanguageModel,
        question: Question,
        ownPath: AnswerPath,
    ) {
        val target = question.answerIn?.takeIf { it != LANGUAGE }
        val path = if (target == null || question.pickFrom != null) AnswerPath.ENGLISH_ML_KIT else ownPath
        val asked = if (path == AnswerPath.ENGLISH_ML_KIT) LANGUAGE else target ?: LANGUAGE
        val name = if (chosen === model) "Gemini Nano" else chosen.modelName
        if (question.pickFrom != null) {
            log.i("Asking ${name ?: "Gemini Nano"} to pick among ${question.pickFrom.size} dictionary senses")
        } else if (target != null) {
            log.i("Answer path for $name: $path")
        }
        val prompt = if (question.pickFrom != null) {
            SensePick.prompt(question.expression, question.context, question.source, question.pickFrom)
        } else {
            LookupPrompt.build(
                question.expression,
                question.context,
                question.about,
                asked.englishName.takeIf { path == AnswerPath.DIRECT },
                question.source,
                question.senses,
                question.sensesOf,
                withExample = (question.answerIn ?: LANGUAGE) == question.source,
            )
        }
        emit(
            ExplainUpdate.Asking(
                chosen.modelName?.let { LookupSource.OnDevice(it) } ?: LookupSource.GeminiNano,
                asked,
            ),
        )
        val started = clock()
        var english: String? = null
        for (attempt in 1..MAX_ATTEMPTS) {
            try {
                answering(chosen) { answer ->
                    if (path == AnswerPath.ENGLISH_SELF) {
                        val written = english ?: buildString { answer(prompt).collect { append(it) } }.also {
                            english = it
                            log.i("Answered in English in ${clock() - started} ms; the model translates it")
                        }
                        val fields = LookupPrompt.answerFields(written)
                        if (fields == null) {
                            emit(ExplainUpdate.Text(written))
                        } else {
                            val translating = clock()
                            val translation =
                                LookupPrompt.translation(question.expression, fields, asked, question.source)
                            stream(answer(translation))
                            log.i("Translated by the model in ${clock() - translating} ms")
                        }
                    } else {
                        stream(answer(prompt))
                    }
                }
                log.i("Answered in ${clock() - started} ms")
                return
            } catch (e: ModelFailure) {
                if (!ModelGate.isBusy(e.cause)) throw e
                log.w("Gemini Nano busy (attempt $attempt of $MAX_ATTEMPTS)")
                if (attempt < MAX_ATTEMPTS) delay(BUSY_RETRY_MS)
            }
        }
        emit(ExplainUpdate.Unavailable(LookupMessage.GeminiBusy))
    }

    /** Emits the answer as it grows. */
    private suspend fun FlowCollector<ExplainUpdate>.stream(answer: Flow<String>) {
        val text = StringBuilder()
        answer.collect { chunk ->
            text.append(chunk)
            emit(ExplainUpdate.Text(text.toString()))
        }
    }

    /**
     * An error a model itself threw, kept apart from one thrown by whoever collects the updates (a
     * failed translation, say): only the model's own may be answered by asking another one.
     */
    private class ModelFailure(override val cause: Exception) : Exception(cause)

    /**
     * Runs [block] as one answer of [chosen]'s ([LanguageModel.answering]), holding the [gate]. The
     * model's own errors, while it gets ready or answers, become [ModelFailure]s; [block]'s don't.
     */
    private suspend fun answering(chosen: LanguageModel, block: suspend ((String) -> Flow<String>) -> Unit) =
        gate.withModel {
            var ready = false
            try {
                chosen.answering { generate ->
                    ready = true
                    block { prompt -> flow { emitAll(generate(prompt)) }.catch { e -> throw failure(e) } }
                }
            } catch (e: Exception) {
                throw if (ready) e else failure(e)
            }
        }

    private inline fun <T> fromModel(block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        throw failure(e)
    }

    /** [error] as a [ModelFailure]; cancellation and the JVM's own errors stay what they are. */
    private fun failure(error: Throwable): Throwable =
        if (error is CancellationException || error !is Exception) error else ModelFailure(error)

    companion object {
        /**
         * The language models explain in unless their [AnswerPath] is direct: Gemini Nano's Prompt
         * API is validated for English (and Korean) only. Other answer languages are translated
         * from it ([LookupEngine]).
         */
        val LANGUAGE = LookupLanguage.ENGLISH

        /** Why the on-device model takes over, for the debug log. */
        private val WHY = mapOf(
            LookupMessage.GeminiOff to "Gemini Nano is off",
            LookupMessage.GeminiUnavailable to "Gemini Nano isn't available",
            LookupMessage.GeminiNotResponding to "Gemini Nano isn't responding",
        )

        private const val MAX_ATTEMPTS = 3
        private const val BUSY_RETRY_MS = 1_500L
    }
}
