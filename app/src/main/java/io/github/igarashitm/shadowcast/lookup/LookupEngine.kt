package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.debug.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow

sealed interface LookupUpdate {
    data object DownloadingModel : LookupUpdate

    /** The translation model for [language] is downloading (first use only). */
    data class DownloadingTranslation(val language: LookupLanguage) : LookupUpdate

    /** The answer so far; [done] once it is complete. */
    data class Text(val text: String, val done: Boolean) : LookupUpdate
    data class Unavailable(val reason: String) : LookupUpdate
}

/**
 * Explains a selected expression in the user's language: Gemini Nano's English answer, translated
 * on-device field by field when another language is chosen. Without Gemini Nano, a translation of
 * the expression and its sentence is shown instead.
 *
 * With [answerDirectly] (a debug experiment), Gemini Nano is asked to answer in the language itself,
 * to compare quality with translation on a device.
 */
class LookupEngine(
    private val explainer: Explainer,
    private val translator: Translator,
    private val log: Logger = Logger.debugLog("Lookup"),
) {
    fun lookUp(
        expression: String,
        context: String,
        about: String?,
        language: LookupLanguage,
        answerDirectly: Boolean = false,
    ): Flow<LookupUpdate> = flow {
        if (!language.isEnglish && !answerDirectly && !prepareTranslation(language)) return@flow
        val answerIn = language.englishName.takeIf { !language.isEnglish && answerDirectly }
        var english = ""
        explainer.explain(expression, context, about, answerIn).collect { update ->
            when (update) {
                ExplainUpdate.DownloadingModel -> emit(LookupUpdate.DownloadingModel)

                is ExplainUpdate.Text -> {
                    english = update.text
                    emit(LookupUpdate.Text(english, done = false))
                }

                is ExplainUpdate.Unavailable -> {
                    english = ""
                    if (language.isEnglish || answerDirectly) {
                        emit(LookupUpdate.Unavailable(update.reason))
                    } else {
                        emit(translationOnly(expression, context, language, update.reason))
                    }
                }
            }
        }
        if (english.isEmpty()) return@flow
        if (language.isEnglish || answerDirectly) {
            emit(LookupUpdate.Text(english, done = true))
        } else {
            emit(LookupUpdate.Text(translated(expression, english, language), done = true))
        }
    }

    private suspend fun FlowCollector<LookupUpdate>.prepareTranslation(language: LookupLanguage): Boolean {
        if (translator.isReady(ENGLISH, language.code)) return true
        emit(LookupUpdate.DownloadingTranslation(language))
        return try {
            translator.download(ENGLISH, language.code)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w("Translation model for ${language.code} failed to download", e)
            emit(
                LookupUpdate.Unavailable(
                    "Couldn't download the ${language.englishName} translation model. " +
                        "Check your connection and try again, or switch the lookup language to English.",
                ),
            )
            false
        }
    }

    /** The answer with each field translated, and the expression in both languages. */
    private suspend fun translated(expression: String, english: String, language: LookupLanguage): String {
        val lines = mutableListOf("「${translator.translate(expression, ENGLISH, language.code)}」 ($expression)")
        for (field in LookupAnswer.parse(english)) {
            if (field.label == "Japanese") continue
            val label = field.label?.let {
                language.labels?.get(it) ?: translator.translate(it, ENGLISH, language.code)
            }
            val value = translator.translate(field.value, ENGLISH, language.code)
            val text = if (field.label == "Example") "${field.value}\n$value" else value
            lines += if (label != null) "$label: $text" else text
        }
        return lines.joinToString("\n")
    }

    private suspend fun translationOnly(
        expression: String,
        context: String,
        language: LookupLanguage,
        reason: String,
    ): LookupUpdate {
        log.i("Gemini Nano unavailable ($reason); showing a translation instead")
        return LookupUpdate.Text(
            listOf(
                "「${translator.translate(expression, ENGLISH, language.code)}」 ($expression)",
                translator.translate(context.trim(), ENGLISH, language.code),
                "",
                "Machine translation only: $reason",
            ).joinToString("\n"),
            done = true,
        )
    }

    private companion object {
        val ENGLISH = LookupLanguage.ENGLISH.code
    }
}
