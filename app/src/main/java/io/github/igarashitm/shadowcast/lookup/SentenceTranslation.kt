package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.language.Languages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList

/**
 * The Japanese translation of an English lookup's sentence (#93), by the model [find] gives for the
 * lookup, or null where the lookup goes on as before: a local model that translates only, so the
 * card pairs it with the dictionary entry in place of an explanation. Shares the device with
 * transcription through [gate], as the [Explainer] does.
 */
class SentenceTranslation(private val gate: ModelGate, private val find: suspend (LookupRequest) -> LanguageModel?) {
    suspend fun modelFor(request: LookupRequest): LanguageModel? = if (appliesTo(request)) find(request) else null

    /** The translation of [request]'s sentence by [model]; null when it came back empty. */
    suspend fun translate(model: LanguageModel, request: LookupRequest): String? = gate.withModel {
        model.generate(request.sentence ?: request.context).toList().joinToString("").trim().ifEmpty { null }
    }

    companion object {
        /** English looked up in Japanese, the only direction the model was chosen for. */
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
