package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.debug.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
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
     * [language]: the lookup language for an on-device model (#83), [Explainer.LANGUAGE] for
     * Gemini Nano.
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
 * Shares the model with transcription through [gate]; retries a few times when AICore is busy.
 *
 * Where Gemini Nano is off or unavailable, [local] may give a small open model the user has
 * downloaded (#43), asked with the same dictionary-grounded prompt through the same gate. Gemini
 * Nano stays the first choice where it works.
 *
 * Gemini Nano explains in [LANGUAGE], the only language its Prompt API is validated for, and the
 * lookup translates that. An on-device model is asked in `answerIn`, the lookup language, itself
 * (#83): translating its answer field by field garbled meanings, and the lookup checks the answer's
 * language and translates only when the model didn't follow ([AnswerLanguage]). The debug switch
 * `geminiAnswersDirectly` asks Gemini Nano that way too.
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
        geminiAnswersDirectly: Boolean = false,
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
        val asked = answerIn?.takeIf { onDevice || geminiAnswersDirectly } ?: LANGUAGE
        val prompt =
            LookupPrompt.build(
                expression,
                context,
                about,
                asked.englishName.takeIf {
                    asked != LANGUAGE
                },
                source,
                senses,
            )
        emit(
            ExplainUpdate.Asking(
                chosen.modelName?.let { LookupSource.OnDevice(it) } ?: LookupSource.GeminiNano,
                asked,
            ),
        )
        val started = clock()
        for (attempt in 1..MAX_ATTEMPTS) {
            val text = StringBuilder()
            try {
                gate.withModel {
                    chosen.generate(prompt).collect { chunk ->
                        text.append(chunk)
                        emit(ExplainUpdate.Text(text.toString()))
                    }
                }
                log.i("Answered in ${clock() - started} ms, ${text.length} chars")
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
