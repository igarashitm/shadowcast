package io.github.igarashitm.shadowcast.benchmark

import android.content.Context
import android.net.Uri
import android.os.Build
import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.asr.AsrModel
import io.github.igarashitm.shadowcast.asr.AsrModelStore
import io.github.igarashitm.shadowcast.asr.SherpaOfflineAsr
import io.github.igarashitm.shadowcast.audio.AudioDecoder
import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.audio.PhraseSegmenter
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport.EngineRun
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport.PhraseTiming
import io.github.igarashitm.shadowcast.transcript.MlKitTranscriber
import io.github.igarashitm.shadowcast.transcript.TranscriptionUpdate
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.withContext

/** The audio a benchmark runs on: the first [limitMs] of [uri] (all of it when null), with an optional reference. */
data class BenchmarkAudio(
    val label: String,
    val uri: Uri,
    val limitMs: Long?,
    val reference: AsrBenchmarkReport.Reference?,
)

/**
 * Runs the ASR benchmark (#40) on a device: downloads candidate models ([AsrModelStore]), cuts the audio
 * into phrases with the app's own [PhraseSegmenter], and times a sherpa-onnx model and ML Kit Basic
 * on the same audio. Everything measurable off the device lives in [AsrBenchmarkReport].
 *
 * ML Kit runs through the app's normal transcriber with Gemini Nano turned off, retries included,
 * so its numbers are what a device without Gemini Nano gets today.
 */
class AsrBenchmarkRunner(
    private val context: Context,
    private val models: AsrModelStore,
    private val gate: ModelGate,
) {
    fun isDownloaded(model: AsrModel): Boolean = models.isDownloaded(model)

    suspend fun download(model: AsrModel, progress: (Long, Long) -> Unit) = models.download(model, progress)

    fun delete(model: AsrModel) = models.delete(model)

    /** Runs [model] (when given) and, with [mlKit], ML Kit Basic over [audio]; [status] describes progress. */
    suspend fun run(
        audio: BenchmarkAudio,
        model: AsrModel?,
        mlKit: Boolean,
        status: (String) -> Unit,
    ): AsrBenchmarkReport {
        status("Cutting the audio into phrases…")
        val phrases = phrases(audio)
        val audioMs = phrases.lastOrNull()?.endMs ?: 0L
        val runs = listOfNotNull(
            model?.let { runSherpa(it, phrases, status) },
            if (mlKit) runMlKit(audio, status) else null,
        )
        return AsrBenchmarkReport(audio.label, audioMs, audio.reference, runs, device())
    }

    private suspend fun phrases(audio: BenchmarkAudio): List<Phrase> {
        val limit = audio.limitMs ?: Long.MAX_VALUE
        val segmenter = PhraseSegmenter()
        val phrases = mutableListOf<Phrase>()
        AudioDecoder.decode(context, audio.uri).takeWhile {
            (phrases.lastOrNull()?.endMs ?: 0L) < limit
        }.collect { pcm ->
            phrases += segmenter.feed(pcm)
        }
        phrases += segmenter.flush()
        return phrases.filter { it.startMs < limit }
    }

    private suspend fun runSherpa(model: AsrModel, phrases: List<Phrase>, status: (String) -> Unit): EngineRun =
        withContext(Dispatchers.Default) {
            status("Loading ${model.name}…")
            var peak = residentBytes()
            val loadStarted = System.currentTimeMillis()
            val asr = try {
                SherpaOfflineAsr(model, models.modelDir(model))
            } catch (e: Exception) {
                return@withContext EngineRun(model.name, model.summary, null, emptyList(), "", peak, e.toString())
            }
            val loadMs = System.currentTimeMillis() - loadStarted
            try {
                val timings = phrases.mapIndexed { i, phrase ->
                    currentCoroutineContext().ensureActive()
                    status("${model.name}: phrase ${i + 1} of ${phrases.size}")
                    val started = System.currentTimeMillis()
                    val recognized = asr.recognize(phrase.samples)
                    peak = maxOf(peak ?: 0, residentBytes() ?: 0)
                    PhraseTiming(
                        phrase.endMs - phrase.startMs,
                        System.currentTimeMillis() - started,
                        recognized.text,
                        recognized.hasTimestamps,
                        phrase.startMs,
                    )
                }
                EngineRun(model.name, model.summary, loadMs, timings, timings.joinToString(" ") { it.text }, peak)
            } finally {
                asr.close()
            }
        }

    private suspend fun runMlKit(audio: BenchmarkAudio, status: (String) -> Unit): EngineRun {
        val limit = audio.limitMs ?: Long.MAX_VALUE
        val transcriber = MlKitTranscriber(context, gate, useGeminiNano = { false })
        val words = mutableListOf<String>()
        val timings = mutableListOf<PhraseTiming>()
        var peak = residentBytes()
        var lastMs = 0L
        var lastAt = System.currentTimeMillis()
        var phraseWords = mutableListOf<String>()
        status("ML Kit Basic…")
        return try {
            transcriber.transcribe(audio.uri).transformWhile { update ->
                emit(update)
                !(update is TranscriptionUpdate.Progress && update.processedMs >= limit)
            }.collect { update ->
                when (update) {
                    is TranscriptionUpdate.Segment -> phraseWords += update.segment.words.map { it.text }

                    is TranscriptionUpdate.Progress -> {
                        val now = System.currentTimeMillis()
                        timings += PhraseTiming(
                            update.processedMs - lastMs,
                            now - lastAt,
                            phraseWords.joinToString(" "),
                            startMs = lastMs,
                        )
                        words += phraseWords
                        phraseWords = mutableListOf()
                        lastMs = update.processedMs
                        lastAt = now
                        peak = maxOf(peak ?: 0, residentBytes() ?: 0)
                        status("ML Kit Basic: ${lastMs / 1000} s")
                    }

                    else -> Unit
                }
            }
            EngineRun("ML Kit Basic", null, null, timings, words.joinToString(" "), peak)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            EngineRun("ML Kit Basic", null, null, timings, words.joinToString(" "), peak, e.message ?: e.toString())
        }
    }

    /** The app's resident memory now (VmRSS), or null when /proc can't be read. */
    private fun residentBytes(): Long? = runCatching {
        File("/proc/self/status").readLines().firstOrNull { it.startsWith("VmRSS:") }
            ?.split(Regex("\\s+"))?.getOrNull(1)?.toLong()?.times(1024)
    }.getOrNull()

    private fun device(): String = "${Build.MANUFACTURER} ${Build.MODEL} (${Build.SOC_MODEL}), Android " +
        "${Build.VERSION.RELEASE}, ${Runtime.getRuntime().availableProcessors()} cores, ${Build.SUPPORTED_ABIS.first()}"
}
