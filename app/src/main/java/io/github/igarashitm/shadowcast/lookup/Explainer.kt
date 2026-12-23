package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.debug.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow

sealed interface ExplainUpdate {
    data object DownloadingModel : ExplainUpdate

    /** The explanation so far; grows as the model streams tokens. */
    data class Text(val text: String) : ExplainUpdate
    data class Unavailable(val reason: LookupMessage) : ExplainUpdate

    /** Gemini Nano isn't answering, for [reason] (off or unavailable); the on-device model is. */
    data class Limited(val reason: LookupMessage) : ExplainUpdate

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
 * Where Gemini Nano is off or unavailable, [local] may give a small open model the user has
 * downloaded (#43), asked with the same dictionary-grounded prompt through the same gate. Gemini
 * Nano stays the first choice where it works.
 *
 * Gemini Nano explains in [LANGUAGE], the only language its Prompt API is validated for, and the
 * lookup translates that. How an on-device model's answer reaches `answerIn`, the lookup language,
 * is the model's own [AnswerPath], from device tests (#73): in English translated by the model
 * itself (the default), in English with ML Kit translating, or in the lookup language directly (#83).
 * For the last two the lookup checks the answer's language and translates it only when the model
 * didn't follow ([AnswerLanguage]). `geminiPath`, a debug setting, gives Gemini Nano one of the
 * other paths, to compare them on a device.
 *
 * With `pickFrom`, the model doesn't explain: it picks which of the bilingual dictionary's senses
 * fits the passage ([SensePick], #85), in English, whatever the lookup language.
 */
class Explainer(
    private val model: LanguageModel,
    private val gate: ModelGate,
    private val log: Logger = Logger.debugLog("Explainer"),
    private val clock: () -> Long = System::currentTimeMillis,
    private val enabled: () -> Boolean = { true },
    private val local: suspend (LookupLanguage) -> LanguageModel? = { null },
) {
    fun explain(
        expression: String,
        context: String,
        about: String? = null,
        source: LookupLanguage = LookupLanguage.ENGLISH,
        answerIn: LookupLanguage? = null,
        senses: List<String> = emptyList(),
        geminiPath: AnswerPath = AnswerPath.ENGLISH_ML_KIT,
        pickFrom: List<SensePick.Numbered>? = null,
    ): Flow<ExplainUpdate> = flow {
        log.i("Lookup \"$expression\"")
        val availability = if (enabled()) model.availability() else null
        var chosen = model
        if (availability == null || availability == LanguageModel.Availability.UNAVAILABLE) {
            val onDevice = local(source)
            if (onDevice == null) {
                emit(
                    ExplainUpdate.Unavailable(
                        if (availability ==
                            null
                        ) {
                            LookupMessage.GeminiOff
                        } else {
                            LookupMessage.GeminiUnavailable
                        },
                    ),
                )
                return@flow
            }
            log.i(
                "Gemini Nano ${if (availability == null) "is off" else "isn't available"}; explaining with the on-device model",
            )
            emit(
                ExplainUpdate.Limited(
                    if (availability ==
                        null
                    ) {
                        LookupMessage.GeminiOff
                    } else {
                        LookupMessage.GeminiUnavailable
                    },
                ),
            )
            chosen = onDevice
        }
        when (availability) {
            null, LanguageModel.Availability.AVAILABLE -> Unit

            LanguageModel.Availability.DOWNLOADABLE -> {
                emit(ExplainUpdate.DownloadingModel)
                if (model.download() != null) {
                    emit(ExplainUpdate.Unavailable(LookupMessage.GeminiDownloadFailed))
                    return@flow
                }
            }

            LanguageModel.Availability.UNAVAILABLE -> Unit
        }

        val onDevice = chosen !== model
        val target = answerIn?.takeIf { it != LANGUAGE }
        val path = when {
            target == null || pickFrom != null -> AnswerPath.ENGLISH_ML_KIT
            onDevice -> chosen.answerPath
            else -> geminiPath
        }
        val asked = if (path == AnswerPath.ENGLISH_ML_KIT) LANGUAGE else target ?: LANGUAGE
        if (pickFrom != null) {
            log.i("Asking ${chosen.modelName ?: "Gemini Nano"} to pick among ${pickFrom.size} dictionary senses")
        } else if (target != null) {
            log.i("Answer path for ${if (onDevice) chosen.modelName else "Gemini Nano"}: $path")
        }
        val prompt = if (pickFrom != null) {
            SensePick.prompt(expression, context, source, pickFrom)
        } else {
            LookupPrompt.build(
                expression,
                context,
                about,
                asked.englishName.takeIf { path == AnswerPath.DIRECT },
                source,
                senses,
                withExample = (answerIn ?: LANGUAGE) == source,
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
                gate.withModel {
                    if (path == AnswerPath.ENGLISH_SELF) {
                        val answer = english ?: buildString { chosen.generate(prompt).collect { append(it) } }.also {
                            english = it
                            log.i("Answered in English in ${clock() - started} ms; the model translates it")
                        }
                        val fields = LookupPrompt.answerFields(answer)
                        if (fields == null) {
                            emit(ExplainUpdate.Text(answer))
                        } else {
                            val translating = clock()
                            stream(chosen.generate(LookupPrompt.translation(expression, fields, asked, source)))
                            log.i("Translated by the model in ${clock() - translating} ms")
                        }
                    } else {
                        stream(chosen.generate(prompt))
                    }
                }
                log.i("Answered in ${clock() - started} ms")
                return@flow
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!ModelGate.isBusy(e)) throw e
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

    companion object {
        /**
         * The language Gemini Nano explains in: its Prompt API is validated for English (and
         * Korean) only, so other answer languages are translated from it ([LookupEngine]).
         */
        val LANGUAGE = LookupLanguage.ENGLISH

        private const val MAX_ATTEMPTS = 3
        private const val BUSY_RETRY_MS = 1_500L
    }
}
