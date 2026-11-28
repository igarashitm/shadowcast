package io.github.igarashitm.shadowcast.lookup

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import io.github.igarashitm.shadowcast.debug.DebugLog
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/**
 * [Translator] backed by ML Kit Translation. Models (about 30 MB per language) are downloaded from
 * Google on first use, then translation works offline. One client per target language is kept.
 */
class MlKitTranslator : Translator {
    private val clients = HashMap<String, com.google.mlkit.nl.translate.Translator>()
    private val lock = Mutex()
    private val models = RemoteModelManager.getInstance()

    override suspend fun isReady(language: String): Boolean = models.isModelDownloaded(model(language)).await() &&
        models.isModelDownloaded(model(TranslateLanguage.ENGLISH)).await()

    override suspend fun download(language: String) {
        DebugLog.i(TAG, "Downloading the $language translation model")
        try {
            client(language).downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
        } catch (e: Exception) {
            throw IOException("Translation model download failed: ${e.message}", e)
        }
        DebugLog.i(TAG, "Translation model $language ready")
    }

    override suspend fun translate(text: String, language: String): String =
        if (text.isBlank()) text else client(language).translate(text).await()

    private fun model(language: String) = TranslateRemoteModel.Builder(language).build()

    private suspend fun client(language: String) = lock.withLock {
        clients.getOrPut(language) {
            val target = TranslateLanguage.fromLanguageTag(language)
                ?: throw IOException("Translation into $language isn't supported")
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.ENGLISH)
                    .setTargetLanguage(target)
                    .build(),
            )
        }
    }

    private companion object {
        const val TAG = "Translator"
    }
}
