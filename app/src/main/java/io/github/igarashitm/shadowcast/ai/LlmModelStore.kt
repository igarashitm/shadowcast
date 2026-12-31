package io.github.igarashitm.shadowcast.ai

import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.download.AudioDownloader
import io.github.igarashitm.shadowcast.speaker.ModelFailure
import io.github.igarashitm.shadowcast.speaker.ModelState
import io.github.igarashitm.shadowcast.speaker.SpeakerModelStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * On-device lookup models (#43) in [dir]: downloaded on request from their pinned Hugging Face
 * file, checked against its size and SHA-256, and deleted on request. Lookups, Settings and the
 * debug benchmark share it, so a model downloaded for one is there for the others.
 */
class LlmModelStore(private val dir: File, private val downloader: AudioDownloader) {
    private val _states = MutableStateFlow(LlmModels.STORED.associate { it.id to stateOnDisk(it) })

    val states: StateFlow<Map<String, ModelState>> = _states.asStateFlow()

    fun file(model: LlmModel) = File(dir, model.file)

    fun isDownloaded(model: LlmModel): Boolean = model.files.all { File(dir, it.name).length() == it.bytes }

    fun installed(): Set<String> = LlmModels.STORED.filter(::isDownloaded).map { it.id }.toSet()

    suspend fun download(model: LlmModel, progress: (Long, Long) -> Unit = { _, _ -> }) {
        val total = model.downloadBytes
        set(model, ModelState.Downloading(0, total))
        try {
            var before = 0L
            for (part in model.files) {
                val out = File(dir, part.name)
                if (out.length() != part.bytes) {
                    downloader.download(part.url, out, minFreeBytes = part.bytes * 2) { bytes, _ ->
                        progress(before + bytes, total)
                        set(model, ModelState.Downloading(before + bytes, total))
                    }
                }
                if (!isIntact(out, part)) {
                    out.delete()
                    throw IOException("${part.name} is damaged (size or SHA-256 doesn't match)")
                }
                before += part.bytes
            }
            val out = file(model)
            DebugLog.i(TAG, "Downloaded ${model.name} (${model.summary})")
            set(model, ModelState.Ready(out))
        } catch (e: CancellationException) {
            set(model, stateOnDisk(model))
            throw e
        } catch (e: Exception) {
            set(model, ModelState.Failed(ModelFailure.Download(model.name, e.message ?: e.javaClass.simpleName)))
            throw e
        }
    }

    fun delete(model: LlmModel) {
        for (part in model.files) File(dir, part.name).delete()
        set(model, ModelState.Missing)
        DebugLog.i(TAG, "Deleted ${model.name}")
    }

    /**
     * Deletes what was downloaded, also in part, for models the app no longer has
     * ([LlmModels.REMOVED_FILES]), as nothing else can. Anything else in [dir] is left alone.
     */
    fun deleteRemoved() {
        for (name in LlmModels.REMOVED_FILES) {
            val file = File(dir, name)
            val deleted = listOf(file, AudioDownloader.partFile(file)).count { it.delete() }
            if (deleted > 0) DebugLog.i(TAG, "Deleted the removed model $name")
        }
    }

    private suspend fun isIntact(file: File, part: LlmModel.ModelFile): Boolean =
        file.length() == part.bytes && withContext(Dispatchers.IO) { SpeakerModelStore.sha256(file) } == part.sha256

    /**
     * Takes over the CAT-Translate files the translation benchmark kept in [folder] before the two
     * shared them (#93), when they are the ones this store downloads and it has none yet. [folder],
     * over 500 MB nothing shows any more, is deleted either way.
     */
    suspend fun adoptCat(folder: File) {
        if (!folder.exists()) return
        val model = LlmModels.CAT
        val found = model.files.associateWith { File(folder, it.path) }
        if (!isDownloaded(model) && found.all { (part, file) -> isIntact(file, part) }) {
            dir.mkdirs()
            val moved = found.all { (part, file) -> file.renameTo(File(dir, part.name)) }
            if (moved) set(model, stateOnDisk(model))
            DebugLog.i(TAG, if (moved) "Took over the benchmark's ${model.name}" else "Couldn't move ${model.name}")
        }
        folder.deleteRecursively()
    }

    private fun stateOnDisk(model: LlmModel): ModelState =
        if (isDownloaded(model)) ModelState.Ready(file(model)) else ModelState.Missing

    private fun set(model: LlmModel, state: ModelState) = _states.update { it + (model.id to state) }

    private companion object {
        const val TAG = "Llm"
    }
}
