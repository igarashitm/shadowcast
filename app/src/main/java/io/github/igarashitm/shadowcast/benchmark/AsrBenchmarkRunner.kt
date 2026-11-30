package io.github.igarashitm.shadowcast.benchmark

import android.content.Context
import android.net.Uri
import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.asr.AsrModel
import io.github.igarashitm.shadowcast.asr.AsrModelStore
import io.github.igarashitm.shadowcast.asr.SherpaOfflineAsr
import io.github.igarashitm.shadowcast.audio.AudioDecoder
import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.audio.PhraseSegmenter
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport.EngineRun
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkReport.PhraseTiming
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.transcript.MlKitTranscriber
import io.github.igarashitm.shadowcast.transcript.ResumePoint
import io.github.igarashitm.shadowcast.transcript.TranscriptionUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.withContext

/**
 * The audio a benchmark runs on: [limitMs] of [uri] from [startMs] (to the end when null), in
 * [language], with an optional reference; or, with [clips], separate clips each run as one phrase
 * (FLEURS, #60) and scored against a [AsrBenchmarkReport.Reference.Clips] in the same order.
 */
data class BenchmarkAudio(
    val label: String,
    val uri: Uri,
    val limitMs: Long?,
    val reference: AsrBenchmarkReport.Reference?,
    val startMs: Long = 0,
    val language: String = Languages.ENGLISH,
    val clips: List<Uri>? = null,
    val notes: List<String> = emptyList(),
)

/**
 * Runs the ASR benchmark (#40, #60) on a device: downloads candidate models ([AsrModelStore]),
 * cuts the audio into phrases with the app's own [PhraseSegmenter], and times a sherpa-onnx model
 * and ML Kit Basic on the same audio. Everything measurable off the device lives in
 * [AsrBenchmarkReport].
 *
 * ML Kit runs through the app's normal transcriber, retries included, in the audio's language
 * (ja-JP for Japanese): Basic with Gemini Nano turned off, which is what a device without Gemini
 * Nano gets, and Advanced (Gemini Nano) where the device has it for that language. A model download
 * Advanced needs first is shown and left out of the timings. A model runs only on audio in a
 * language it knows.
 */
class AsrBenchmarkRunner(
    private val context: Context,
    private val models: AsrModelStore,
    private val gate: ModelGate,
) {
    fun isDownloaded(model: AsrModel): Boolean = models.isDownloaded(model)

    suspend fun download(model: AsrModel, progress: (Long, Long) -> Unit) = models.download(model, progress)

    fun delete(model: AsrModel) = models.delete(model)

    /** The languages ML Kit Advanced (Gemini Nano) can recognize on this device, of [languages]. */
    suspend fun advancedLanguages(languages: List<String>): Set<String> =
        languages.filter { MlKitTranscriber(context, gate).advancedAvailable(it) }.toSet()

    /**
     * Runs [model] (when given), and ML Kit Basic and Advanced when asked, over the same [audio];
     * [status] describes progress.
     */
    suspend fun run(
        audio: BenchmarkAudio,
        model: AsrModel?,
        mlKit: Boolean,
        status: (String) -> Unit,
        mlKitAdvanced: Boolean = false,
    ): AsrBenchmarkReport {
        status("Cutting the audio into phrases…")
        val phrases = if (audio.clips != null) clipPhrases(audio.clips) else phrases(audio)
        val audioMs = phrases.sumOf { it.endMs - it.startMs }.takeIf { audio.clips != null }
            ?: ((phrases.lastOrNull()?.endMs ?: audio.startMs) - audio.startMs)
        val sherpa = model?.let {
            if (it.supports(audio.language)) {
                runSherpa(it, phrases, status)
            } else {
                EngineRun(
                    it.name,
                    it.summary,
                    null,
                    emptyList(),
                    "",
                    null,
                    "This model doesn't recognize ${audio.language}",
                )
            }
        }
        val runs = listOfNotNull(
            sherpa,
            if (mlKit) runMlKit(audio, advanced = false, status) else null,
            if (mlKitAdvanced) runMlKit(audio, advanced = true, status) else null,
        )
        return AsrBenchmarkReport(audio.label, audioMs, audio.reference, runs, device(), audio.language, audio.notes)
    }

    private suspend fun phrases(audio: BenchmarkAudio): List<Phrase> {
        val end = audio.limitMs?.let { audio.startMs + it } ?: Long.MAX_VALUE
        val segmenter = PhraseSegmenter(startMs = audio.startMs)
        val phrases = mutableListOf<Phrase>()
        AudioDecoder.decode(context, audio.uri, audio.startMs).takeWhile {
            (phrases.lastOrNull()?.endMs ?: 0L) < end
        }.collect { pcm ->
            phrases += segmenter.feed(pcm)
        }
        phrases += segmenter.flush()
        return phrases.filter { it.startMs < end }
    }

    /** Each clip whole as one phrase, one after another on a common timeline. */
    private suspend fun clipPhrases(clips: List<Uri>): List<Phrase> {
        var at = 0L
        return clips.map { uri ->
            val chunks = mutableListOf<ShortArray>()
            AudioDecoder.decode(context, uri).collect { chunks += it }
            val samples = ShortArray(chunks.sumOf { it.size }).also { out ->
                var i = 0
                for (c in chunks) {
                    c.copyInto(out, i)
                    i += c.size
                }
            }
            val ms = samples.size / SAMPLES_PER_MS
            Phrase(at, at + ms, at, at + ms, samples).also { at += ms }
        }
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

    private suspend fun runMlKit(audio: BenchmarkAudio, advanced: Boolean, status: (String) -> Unit): EngineRun {
        val name = mlKitName(advanced, audio.language)
        val transcriber = MlKitTranscriber(context, gate, useGeminiNano = { advanced })
        val timings = mutableListOf<PhraseTiming>()
        var peak = residentBytes()
        if (advanced && !transcriber.advancedAvailable(audio.language)) {
            return EngineRun(
                name,
                null,
                null,
                emptyList(),
                "",
                peak,
                "Not available on this device for ${audio.language}",
            )
        }
        status("$name…")
        val inputs = audio.clips?.map { it to null } ?: listOf(audio.uri to audio.limitMs)
        return try {
            var offset = 0L
            for ((i, input) in inputs.withIndex()) {
                val (uri, limit) = input
                val from = if (audio.clips != null) 0L else audio.startMs
                val end = limit?.let { from + it } ?: Long.MAX_VALUE
                var lastMs = from
                var lastAt = System.currentTimeMillis()
                var phraseWords = mutableListOf<String>()
                val clipWords = mutableListOf<String>()
                var clipStarted = lastAt
                transcriber.transcribe(
                    uri,
                    ResumePoint(from, 0, 0),
                    language = audio.language,
                ).transformWhile { update ->
                    emit(update)
                    !(update is TranscriptionUpdate.Progress && update.processedMs >= end)
                }.collect { update ->
                    when (update) {
                        is TranscriptionUpdate.Segment -> phraseWords += update.segment.words.map { it.text }

                        TranscriptionUpdate.DownloadingModel -> status("$name: downloading its model (not timed)…")

                        is TranscriptionUpdate.Started -> {
                            lastAt = System.currentTimeMillis()
                            clipStarted = lastAt
                        }

                        is TranscriptionUpdate.Progress -> {
                            val now = System.currentTimeMillis()
                            if (audio.clips == null) {
                                timings +=
                                    PhraseTiming(
                                        update.processedMs - lastMs,
                                        now - lastAt,
                                        phraseWords.joinToString(" "),
                                        startMs = lastMs,
                                    )
                            }
                            clipWords += phraseWords
                            phraseWords = mutableListOf()
                            lastMs = update.processedMs
                            lastAt = now
                            peak = maxOf(peak ?: 0, residentBytes() ?: 0)
                            status(
                                if (audio.clips ==
                                    null
                                ) {
                                    "$name: ${lastMs / 1000} s"
                                } else {
                                    "$name: clip ${i + 1} of ${inputs.size}"
                                },
                            )
                        }

                        else -> Unit
                    }
                }
                if (audio.clips != null) {
                    timings +=
                        PhraseTiming(
                            lastMs,
                            System.currentTimeMillis() - clipStarted,
                            clipWords.joinToString(" "),
                            startMs = offset,
                        )
                    offset += lastMs
                }
            }
            EngineRun(name, null, null, timings, timings.joinToString(" ") { it.text }, peak)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            EngineRun(name, null, null, timings, timings.joinToString(" ") { it.text }, peak, e.message ?: e.toString())
        }
    }

    /** The app's resident memory now (VmRSS), or null when /proc can't be read. */
    private fun residentBytes(): Long? = ProcessStats.residentBytes()

    private fun device(): String = ProcessStats.device()

    companion object {
        private const val SAMPLES_PER_MS = 16

        /** How the report names an ML Kit run: "ML Kit Basic", "ML Kit Advanced (Gemini Nano) (ja-JP)". */
        fun mlKitName(advanced: Boolean, language: String): String =
            (if (advanced) "ML Kit Advanced (Gemini Nano)" else "ML Kit Basic") +
                if (language == Languages.ENGLISH) "" else " (${Languages.recognizerLocale(language).toLanguageTag()})"
    }
}
