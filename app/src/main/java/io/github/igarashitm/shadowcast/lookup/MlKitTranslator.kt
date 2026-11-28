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
 * Google on first use, then translation works offline. One client per language pair is kept; ML Kit
 * pivots through English between two other languages, so that pair needs the English model too.
 */
class MlKitTranslator : Translator {
    private val clients = HashMap<Pair<String, String>, com.google.mlkit.nl.translate.Translator>()
    private val lock = Mutex()
    private val models = RemoteModelManager.getInstance()

    override suspend fun isReady(source: String, target: String): Boolean =
        source == target || listOf(source, target, TranslateLanguage.ENGLISH).distinct().all { language ->
            models.isModelDownloaded(model(language)).await()
        }

    override suspend fun download(source: String, target: String) {
        if (source == target) return
        DebugLog.i(TAG, "Downloading the $source → $target translation models")
        try {
            client(source, target).downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
        } catch (e: Exception) {
            throw IOException("Translation model download failed: ${e.message}", e)
        }
        DebugLog.i(TAG, "Translation models $source → $target ready")
    }

    override suspend fun translate(text: String, source: String, target: String): String =
        if (text.isBlank() || source == target) text else client(source, target).translate(text).await()

    private fun model(language: String) = TranslateRemoteModel.Builder(language).build()

    private suspend fun client(source: String, target: String) = lock.withLock {
        clients.getOrPut(source to target) {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(mlKitLanguage(source))
                    .setTargetLanguage(mlKitLanguage(target))
                    .build(),
            )
        }
    }

    private fun mlKitLanguage(code: String): String =
        TranslateLanguage.fromLanguageTag(code) ?: throw IOException("Translation of $code isn't supported")

    private companion object {
        const val TAG = "Translator"
    }
}
