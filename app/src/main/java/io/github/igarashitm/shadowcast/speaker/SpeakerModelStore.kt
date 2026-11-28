package io.github.igarashitm.shadowcast.speaker

import io.github.igarashitm.shadowcast.download.AudioDownloader
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Where a speaker model is: not on the device yet, on its way, usable, or broken. */
sealed interface ModelState {
    data object Missing : ModelState
    data class Downloading(val bytes: Long, val total: Long?) : ModelState
    data class Ready(val file: File) : ModelState
    data class Failed(val message: String) : ModelState
}

/** Which model speaker labels use: the one Shadowcast downloads, or a file the user picked. */
enum class ModelChoice { Default, Custom }

/**
 * Keeps speaker models in [dir]: the [defaultModel], downloaded on request and
 * checked against its SHA-256, and a model file the user imports. [validate] loads a model and
 * throws if it isn't a usable speaker embedding model (sherpa-onnx on a device).
 */
class SpeakerModelStore(
    private val dir: File,
    private val downloader: AudioDownloader,
    private val validate: (File) -> Unit,
    private val defaultModel: SpeakerModel = SpeakerModels.DEFAULT,
) {
    private val defaultFile = File(dir, defaultModel.id + ".onnx")
    private val customFile = File(dir, SpeakerModels.CUSTOM_FILE)

    private val _default =
        MutableStateFlow(if (defaultFile.exists()) ModelState.Ready(defaultFile) else ModelState.Missing)
    private val _custom =
        MutableStateFlow(if (customFile.exists()) ModelState.Ready(customFile) else ModelState.Missing)
    val default: StateFlow<ModelState> = _default.asStateFlow()
    val custom: StateFlow<ModelState> = _custom.asStateFlow()

    /** The model file for [choice], if it's ready. */
    fun file(choice: ModelChoice): File? =
        ((if (choice == ModelChoice.Default) _default else _custom).value as? ModelState.Ready)?.file

    suspend fun downloadDefault() {
        if (_default.value is ModelState.Ready || _default.value is ModelState.Downloading) return
        val model = defaultModel
        _default.value = ModelState.Downloading(0, model.bytes)
        _default.value = try {
            downloader.download(model.url, defaultFile, minFreeBytes = model.bytes * 2) { bytes, total ->
                _default.value = ModelState.Downloading(bytes, total ?: model.bytes)
            }
            if (sha256(defaultFile) != model.sha256) {
                defaultFile.delete()
                throw IOException("The downloaded model is damaged")
            }
            ModelState.Ready(defaultFile)
        } catch (e: CancellationException) {
            _default.value = ModelState.Missing
            throw e
        } catch (e: Exception) {
            ModelState.Failed(
                "Couldn't download the speaker model (${e.message}). Check your connection and try again.",
            )
        }
    }

    /** Copies a model the user picked into the app and checks that it loads. The caller closes [input]. */
    suspend fun import(input: InputStream) {
        _custom.value = ModelState.Downloading(0, null)
        val part = File(dir, SpeakerModels.CUSTOM_FILE + ".part")
        _custom.value = try {
            withContext(Dispatchers.IO) {
                dir.mkdirs()
                part.outputStream().use { input.copyTo(it) }
                try {
                    validate(part)
                } catch (e: Exception) {
                    throw IOException("This file isn't a sherpa-onnx speaker embedding model", e)
                }
                customFile.delete()
                if (!part.renameTo(customFile)) throw IOException("Couldn't save the model")
            }
            ModelState.Ready(customFile)
        } catch (e: CancellationException) {
            part.delete()
            throw e
        } catch (e: Exception) {
            part.delete()
            ModelState.Failed(e.message ?: "Couldn't use this file")
        }
    }

    fun deleteCustom() {
        customFile.delete()
        _custom.value = ModelState.Missing
    }

    companion object {
        internal fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    md.update(buffer, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
