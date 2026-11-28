package io.github.igarashitm.shadowcast.feed

/** Guesses the language of a short text, as candidates with confidences ([LanguageGuess] picks one). */
fun interface LanguageIdentifier {
    suspend fun candidates(text: String): List<Pair<String, Float>>
}
