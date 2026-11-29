package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.download.AudioDownloader
import io.github.igarashitm.shadowcast.speaker.SpeakerModelStore
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * FLEURS ja test clips on the device for the debug ASR benchmark (#60), in [dir]: the transcript
 * TSV and the clips asked for, extracted from the pinned, SHA-256-checked archive, which is
 * deleted afterwards. Glue over [Fleurs].
 */
class FleursSet(private val dir: File, private val downloader: AudioDownloader) {
    private val tsv = File(dir, "test.tsv")
    private val archive = File(dir, "test.tar.gz")
    private val clipDir = File(dir, "clips")

    /** The first [count] clips with their audio files, downloading what's missing; [progress] says how far. */
    suspend fun prepare(count: Int, progress: (String) -> Unit): List<Pair<Fleurs.Clip, File>> {
        fetch(Fleurs.TSV_URL, tsv, Fleurs.TSV_BYTES, Fleurs.TSV_SHA256) {}
        val clips = withContext(Dispatchers.IO) { Fleurs.parseTsv(tsv.readText()) }.take(count)
        val missing = clips.filter { !File(clipDir, it.file).exists() }
        if (missing.isNotEmpty()) {
            fetch(Fleurs.AUDIO_URL, archive, Fleurs.AUDIO_BYTES, Fleurs.AUDIO_SHA256) { done ->
                progress("Downloading FLEURS ja test audio: ${done * 100 / Fleurs.AUDIO_BYTES}%")
            }
            progress("Extracting ${missing.size} clips…")
            val written = withContext(Dispatchers.IO) {
                GZIPInputStream(archive.inputStream().buffered()).use {
                    Fleurs.extract(it, missing.map { c -> c.file }.toSet(), clipDir)
                }
            }
            archive.delete()
            DebugLog.i(TAG, "Extracted $written of ${missing.size} FLEURS clips")
        }
        return clips.mapNotNull { clip -> File(clipDir, clip.file).takeIf { it.exists() }?.let { clip to it } }
    }

    fun delete() {
        dir.deleteRecursively()
    }

    private suspend fun fetch(url: String, out: File, bytes: Long, sha256: String, progress: (Long) -> Unit) {
        if (out.length() == bytes) return
        out.parentFile?.mkdirs()
        downloader.download(url, out, minFreeBytes = bytes * 2) { done, _ -> progress(done) }
        val ok = out.length() == bytes && withContext(Dispatchers.IO) { SpeakerModelStore.sha256(out) } == sha256
        if (!ok) {
            out.delete()
            throw IOException("${out.name} is damaged (size or SHA-256 doesn't match)")
        }
    }

    private companion object {
        const val TAG = "AsrBenchmark"
    }
}
