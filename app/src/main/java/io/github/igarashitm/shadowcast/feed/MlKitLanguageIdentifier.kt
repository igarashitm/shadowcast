package io.github.igarashitm.shadowcast.feed

import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import kotlinx.coroutines.tasks.await

/**
 * [LanguageIdentifier] with ML Kit Language Identification. The bundled artifact carries its
 * model inside the APK, so identification works offline and makes no download or network call.
 */
class MlKitLanguageIdentifier : LanguageIdentifier {
    private val client = LanguageIdentification.getClient(
        LanguageIdentificationOptions.Builder().setConfidenceThreshold(MIN_REPORTED).build(),
    )

    override suspend fun candidates(text: String): List<Pair<String, Float>> =
        client.identifyPossibleLanguages(text).await().map { it.languageTag to it.confidence }

    private companion object {
        /** Report weak candidates too; [LanguageGuess] decides what is confident enough. */
        const val MIN_REPORTED = 0.1f
    }
}
