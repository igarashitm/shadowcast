package io.github.igarashitm.shadowcast.lookup

/**
 * On-device translation from English, shared by lookups and transcript translation. Languages are
 * BCP-47 codes such as "ja". The first use of a language downloads its model.
 */
interface Translator {
    suspend fun isReady(language: String): Boolean

    /** Downloads the model for [language]; throws with a readable message when it fails. */
    suspend fun download(language: String)

    suspend fun translate(text: String, language: String): String
}
