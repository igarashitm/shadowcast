package io.github.igarashitm.shadowcast.asr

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
 * Speech recognition models in [dir], one folder per [AsrModel]: downloaded on request from their
 * pinned Hugging Face files, each checked against its size and SHA-256, and deleted on request.
 * The Parakeet engine and the debug ASR benchmark share it, so a model downloaded for one is there
 * for the other.
 */
class AsrModelStore(private val dir: File, private val downloader: AudioDownloader) {
    private val _states = MutableStateFlow(AsrModels.ALL.associate { it.id to stateOnDisk(it) })

    /** Each catalogue model's state, by id. */
    val states: StateFlow<Map<String, ModelState>> = _states.asStateFlow()

    fun modelDir(model: AsrModel) = File(dir, model.id)

    fun isDownloaded(model: AsrModel): Boolean = model.files.all { File(modelDir(model), it.name).length() == it.bytes }

    /** Downloads [model]'s files, checking each one; [progress] gets bytes done and the total. */
    suspend fun download(model: AsrModel, progress: (Long, Long) -> Unit = { _, _ -> }) {
        set(model, ModelState.Downloading(0, model.bytes))
        try {
            val target = modelDir(model)
            var done = 0L
            for (file in model.files) {
                val out = File(target, file.name)
                if (out.length() != file.bytes) {
                    downloader.download(model.url(file), out, minFreeBytes = file.bytes * 2) { bytes, _ ->
                        progress(done + bytes, model.bytes)
                        set(model, ModelState.Downloading(done + bytes, model.bytes))
                    }
                }
                val sha = file.sha256
                val damaged = out.length() != file.bytes ||
                    (sha != null && withContext(Dispatchers.IO) { SpeakerModelStore.sha256(out) } != sha)
                if (damaged) {
                    out.delete()
                    throw IOException("${file.name} is damaged (size or SHA-256 doesn't match)")
                }
                done += file.bytes
                progress(done, model.bytes)
            }
            DebugLog.i("Asr", "Downloaded ${model.name} (${model.summary})")
            set(model, ModelState.Ready(target))
        } catch (e: CancellationException) {
            set(model, stateOnDisk(model))
            throw e
        } catch (e: Exception) {
            set(
                model,
                ModelState.Failed(ModelFailure.Download(model.name, e.message.toString())),
            )
            throw e
        }
    }

    fun delete(model: AsrModel) {
        modelDir(model).deleteRecursively()
        set(model, ModelState.Missing)
        DebugLog.i("Asr", "Deleted ${model.name}")
    }

    /**
     * Deletes what was downloaded for models the app no longer has ([AsrModels.REMOVED]), as nothing
     * else can. Only those folders: anything else in [dir] is left alone.
     */
    fun deleteRemoved() {
        for (id in AsrModels.REMOVED) {
            val folder = File(dir, id)
            if (folder.exists() && folder.deleteRecursively()) DebugLog.i("Asr", "Deleted the removed model $id")
        }
    }

    private fun stateOnDisk(model: AsrModel): ModelState =
        if (isDownloaded(model)) ModelState.Ready(modelDir(model)) else ModelState.Missing

    private fun set(model: AsrModel, state: ModelState) = _states.update { it + (model.id to state) }
}
