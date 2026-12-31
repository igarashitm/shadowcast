package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.download.AudioDownloader
import io.github.igarashitm.shadowcast.speaker.SpeakerModelStore
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The translation benchmark's model files on the device (#88), a folder per [TranslationModel] in
 * [root]: downloaded and checked for M2M100, or copied from files the owner picks for ElanMT.
 * Glue over [TranslationModel].
 */
class TranslationModelStore(private val root: File, private val downloader: AudioDownloader) {
    fun dir(model: TranslationModel) = File(root, model.id)

    fun missing(model: TranslationModel): List<String> =
        model.files.filter { !File(dir(model), it.name).isFile }.map { it.name }

    /**
     * The files LiteRT-LM's CPU backend wrote next to [model] with its weights prepared (hundreds of
     * MB), named after the model file; empty until its first load. [delete] removes them too.
     */
    fun caches(model: TranslationModel): List<File> = model.files.flatMap { file ->
        dir(model).listFiles { f -> f.name.startsWith("${file.name}_") }.orEmpty().asList()
    }

    fun isReady(model: TranslationModel) = missing(model).isEmpty()

    /** Downloads [model]'s missing files, checking each by size and SHA-256; [progress] gets bytes of the whole model. */
    suspend fun download(model: TranslationModel, progress: (Long, Long) -> Unit) {
        val total = model.downloadBytes
        var done = model.files.filter { File(dir(model), it.name).isFile }.sumOf { it.bytes ?: 0 }
        for (file in model.files) {
            val target = File(dir(model), file.name)
            if (target.isFile) continue
            val url = model.url(file) ?: throw IOException("${model.label} isn't downloadable; load its files instead")
            val part = File(target.path + ".part")
            target.parentFile?.mkdirs()
            val before = done
            downloader.download(url, part, minFreeBytes = (total - done) * 2) { bytes, _ ->
                progress(before + bytes, total)
            }
            val ok = part.length() == file.bytes &&
                withContext(Dispatchers.IO) { SpeakerModelStore.sha256(part) } == file.sha256
            if (!ok) {
                part.delete()
                throw IOException("${file.name} is damaged (size or SHA-256 doesn't match)")
            }
            part.renameTo(target)
            done += file.bytes ?: 0
        }
    }

    /** Copies a picked file into [model]'s folder under its plain name, or returns null if the model has no such file. */
    suspend fun import(model: TranslationModel, picked: String, input: InputStream): String? {
        val name = TranslationModel.localName(model, picked) ?: return null
        withContext(Dispatchers.IO) {
            val target = File(dir(model), name)
            target.parentFile?.mkdirs()
            val part = File(target.path + ".part")
            part.outputStream().use { input.copyTo(it) }
            if (!part.renameTo(target)) throw IOException("Couldn't save $name")
            // They belong to the file just replaced.
            caches(model).forEach(File::delete)
        }
        return name
    }

    fun delete(model: TranslationModel) {
        dir(model).deleteRecursively()
    }
}
