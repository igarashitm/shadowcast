package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.LfmPrompt
import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.language.Languages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * What an English expression means in its passage, explained in Japanese by a local model made for
 * Japanese (#93): the one [find] gives for the lookup, or null where the lookup goes on without it.
 * Shares the device with transcription through [gate], as the [Explainer] does, and remembers the
 * last answers, so looking the same words up again shows theirs at once.
 */
class JapaneseExplanation(private val gate: ModelGate, private val find: suspend (LookupRequest) -> LanguageModel?) {
    private data class Question(val model: String?, val expression: String, val passage: String)

    private val answers = object : LinkedHashMap<Question, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Question, String>) = size > REMEMBERED
    }

    suspend fun modelFor(request: LookupRequest): LanguageModel? = if (appliesTo(request)) find(request) else null

    /** [model]'s meaning for [request] as it's written, each item the whole text so far. */
    fun explain(model: LanguageModel, request: LookupRequest): Flow<String> = flow {
        gate.withModel {
            val text = StringBuilder()
            model.generate(LfmPrompt.of(request.expression, passage(request))).collect { piece ->
                text.append(piece)
                emit(LfmPrompt.meaning(text.toString(), complete = false))
            }
            emit(LfmPrompt.meaning(text.toString(), complete = true))
        }
    }

    fun remembered(model: LanguageModel, request: LookupRequest): String? =
        synchronized(answers) { answers[question(model, request)] }

    fun remember(model: LanguageModel, request: LookupRequest, answer: String) {
        synchronized(answers) { answers[question(model, request)] = answer }
    }

    private fun question(model: LanguageModel, request: LookupRequest) =
        Question(model.modelName, request.expression, passage(request))

    private fun passage(request: LookupRequest) = request.passage ?: request.context

    companion object {
        const val REMEMBERED = 50

        /** English looked up in Japanese, which the model and its prompt were chosen for. */
        fun appliesTo(request: LookupRequest): Boolean =
            request.source.code == Languages.ENGLISH && request.answer.code == Languages.JAPANESE

        /**
         * Whether Gemini Nano is on this device, so its explanations stay as they are, even while it
         * is turned off. It counts as here when its state can't be read.
         */
        suspend fun hasGemini(gemini: LanguageModel): Boolean = try {
            gemini.availability() != LanguageModel.Availability.UNAVAILABLE
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            true
        }
    }
}
