package io.github.igarashitm.shadowcast.lookup

/**
 * On-device translation between two languages, shared by lookups and transcript translation.
 * Languages are BCP-47 codes such as "ja". The first use of a language downloads its model.
 * Translating a language into itself returns the text unchanged.
 */
interface Translator {
    suspend fun isReady(source: String, target: String): Boolean

    /** Downloads the models for [source] and [target]; throws with a readable message when it fails. */
    suspend fun download(source: String, target: String)

    suspend fun translate(text: String, source: String, target: String): String
}
