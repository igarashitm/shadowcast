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
    data class Unavailable(val reason: String) : ExplainUpdate
}

/**
 * Explains a selected word or idiom, written in a given source language, in the context of its
 * sentence, using an on-device [model].
 * Shares the model with transcription through [gate]; retries a few times when AICore is busy.
 */
class Explainer(
    private val model: LanguageModel,
    private val gate: ModelGate,
    private val log: Logger = Logger.debugLog("Explainer"),
    private val clock: () -> Long = System::currentTimeMillis,
    private val enabled: () -> Boolean = { true },
) {
    fun explain(
        expression: String,
        context: String,
        about: String? = null,
        source: LookupLanguage = LookupLanguage.ENGLISH,
        answerIn: String? = null,
        senses: List<String> = emptyList(),
    ): Flow<ExplainUpdate> = flow {
        log.i("Lookup \"$expression\"")
        if (!enabled()) {
            emit(
                ExplainUpdate.Unavailable(
                    "Word lookup uses Gemini Nano, which is turned off in Settings. " +
                        "Turn on \"Use Gemini Nano for lookups if available\" there to get explanations.",
                ),
            )
            return@flow
        }
        when (model.availability()) {
            LanguageModel.Availability.AVAILABLE -> Unit

            LanguageModel.Availability.DOWNLOADABLE -> {
                emit(ExplainUpdate.DownloadingModel)
                if (model.download() != null) {
                    emit(ExplainUpdate.Unavailable("Gemini Nano download failed. Check your connection and try again."))
                    return@flow
                }
            }

            LanguageModel.Availability.UNAVAILABLE -> {
                emit(ExplainUpdate.Unavailable("Word lookup uses Gemini Nano, which isn't available on this device."))
                return@flow
            }
        }

        val prompt = LookupPrompt.build(expression, context, about, answerIn, source, senses)
        val started = clock()
        for (attempt in 1..MAX_ATTEMPTS) {
            val text = StringBuilder()
            try {
                gate.withModel {
                    model.generate(prompt).collect { chunk ->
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
        emit(
            ExplainUpdate.Unavailable(
                "Gemini Nano is busy right now, probably with another app. Try again in a moment.",
            ),
        )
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
