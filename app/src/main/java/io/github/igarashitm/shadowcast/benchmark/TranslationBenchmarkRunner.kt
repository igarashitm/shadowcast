package io.github.igarashitm.shadowcast.benchmark

import android.content.Context
import io.github.igarashitm.shadowcast.ai.CatPrompt
import io.github.igarashitm.shadowcast.ai.LlmModelStore
import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.ai.LlmRuntimes
import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.asr.ParakeetEngine
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Direction
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Engine
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Run
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.TestSet
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Variant
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.download.AudioDownloader
import io.github.igarashitm.shadowcast.lookup.Translator
import io.github.igarashitm.shadowcast.speaker.SpeakerModelStore
import io.github.igarashitm.shadowcast.transcript.SpokenCleanup
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs the translation benchmark (#88) on a device: fetches the FLEURS transcripts, reads the test
 * podcast's script from the debug build's assets, and translates each set with ML Kit (the app's
 * [translator]) or a model from [store] (ONNX), or
 * CAT-Translate from [lookupModels] on llama.cpp, timing every sentence and sampling the app's memory.
 * Like the LLM benchmark, it unloads Parakeet and holds the [gate] so transcription waits.
 */
class TranslationBenchmarkRunner(
    private val context: Context,
    val store: TranslationModelStore,
    private val lookupModels: LlmModelStore,
    private val translator: Translator,
    private val downloader: AudioDownloader,
    private val gate: ModelGate,
    private val parakeet: ParakeetEngine,
) {
    private val fleursDir = File(context.filesDir, "benchmark/fleurs-text")

    /** ONNX Runtime threads: the big cores of a phone, at most. */
    val threads: Int = minOf(MAX_THREADS, Runtime.getRuntime().availableProcessors())

    /** The first [count] FLEURS pairs (English, Japanese), downloading the two transcript files once. */
    private suspend fun fleurs(count: Int): List<Pair<String, String>> {
        val english = fetch(Fleurs.EN_TSV_URL, File(fleursDir, "en.tsv"), Fleurs.EN_TSV_BYTES, Fleurs.EN_TSV_SHA256)
        val japanese = fetch(Fleurs.TSV_URL, File(fleursDir, "ja.tsv"), Fleurs.TSV_BYTES, Fleurs.TSV_SHA256)
        return withContext(Dispatchers.IO) {
            TranslationBenchmark.fleursPairs(english.readText(), japanese.readText()).take(count)
        }
    }

    /** The test podcast's sentences, where the debug build bundles it. */
    private fun script(): List<String> = runCatching {
        GroundTruth.parse(context.assets.open(GroundTruth.TRUTH_ASSET).bufferedReader().use { it.readText() })
            .sentences.map { it.text }
    }.getOrDefault(emptyList())

    /** The sets [settings] asks for; only the ones with FLEURS need its transcripts, and so the network. */
    suspend fun sets(settings: TranslationBenchmarkSettings): List<TestSet> {
        val lookups = withContext(Dispatchers.IO) {
            LlmLookupBenchmark.parse(
                context.assets.open(LlmLookupBenchmark.ASSET).bufferedReader().use { it.readText() },
            )
        }
        if (settings.lookupOnly) return listOf(TranslationBenchmark.lookupSentences(lookups))
        return TranslationBenchmark.sets(fleurs(settings.fleursCount), script(), lookups)
            .filter { it.direction in settings.runDirections }
    }

    suspend fun run(variant: Variant, direction: Direction, sets: List<TestSet>, status: (String) -> Unit): Run {
        val mine = sets.filter { it.direction == direction }
        val timed = TranslationBenchmark.timed(mine)
        val model = TranslationModel.of(variant.engine, direction)
        if (variant.engine == Engine.CAT_Q4 && !lookupModels.isDownloaded(LlmModels.CAT)) {
            return Run(variant, direction, error = "${LlmModels.CAT.name} isn't on the device: download it above")
        }
        if (model != null && !store.isReady(model)) {
            return Run(
                variant,
                direction,
                error = "${model.label} isn't on the device (missing ${store.missing(model).joinToString()})",
            )
        }
        if (!parakeet.unloadNow("the translation benchmark needs the memory")) {
            return Run(
                variant,
                direction,
                error = "A transcription is using Parakeet. Close the player, then run again.",
            )
        }
        return gate.withModel {
            coroutineScope {
                val start = ProcessStats.residentBytes()
                var peak = start
                val sampler = launch(Dispatchers.Default) {
                    while (isActive) {
                        peak = maxOf(peak ?: 0, ProcessStats.residentBytes() ?: 0)
                        delay(RSS_SAMPLE_MS)
                    }
                }
                try {
                    status("${variant.label} ${direction.label}: loading…")
                    val loaded = try {
                        load(variant.engine, model, direction)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        DebugLog.e(TAG, "Couldn't load ${variant.label}", e)
                        return@coroutineScope Run(
                            variant,
                            direction,
                            peakRssBytes = peak,
                            startRssBytes = start,
                            error = e.toString(),
                        )
                    }
                    loaded.use { engine ->
                        val times = ArrayList<Long>()
                        var chars = 0
                        val outputs = mine.associate { set ->
                            set.name to set.sentences.mapIndexed { i, sentence ->
                                status(
                                    "${variant.label} ${direction.label}: ${set.name} ${i + 1} of ${set.sentences.size}",
                                )
                                val input = if (variant.cleaned) {
                                    withContext(Dispatchers.Default) {
                                        SpokenCleanup.forTranslation(sentence.text, direction.source)
                                    }
                                } else {
                                    sentence.text
                                }
                                val started = System.nanoTime()
                                val out = try {
                                    engine.translate(input)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    DebugLog.w(TAG, "${variant.label} failed on ${set.name} ${i + 1}", e)
                                    null
                                }
                                if (set in timed) {
                                    times += (System.nanoTime() - started) / NANOS_PER_MS
                                    chars += sentence.text.length
                                }
                                out
                            }
                        }
                        Run(
                            variant,
                            direction,
                            engine.loadMs,
                            outputs,
                            times,
                            chars,
                            peak,
                            start,
                        )
                    }
                } finally {
                    sampler.cancel()
                }
            }
        }
    }

    /** An engine ready to translate, with how long getting it ready took. */
    private abstract class Loaded(val loadMs: Long) : AutoCloseable {
        abstract suspend fun translate(text: String): String
    }

    private suspend fun load(engine: Engine, model: TranslationModel?, direction: Direction): Loaded {
        if (engine == Engine.CAT_Q4) return loadCat()
        if (model == null) {
            if (!translator.isReady(direction.source, direction.target)) {
                translator.download(direction.source, direction.target)
            }
            val started = System.currentTimeMillis()
            translator.translate(WARM_UP.getValue(direction.source), direction.source, direction.target)
            return object : Loaded(System.currentTimeMillis() - started) {
                override suspend fun translate(text: String) =
                    translator.translate(text, direction.source, direction.target)

                override fun close() = Unit
            }
        }
        val started = System.currentTimeMillis()
        val dir = store.dir(model)
        val onnx = withContext(Dispatchers.Default) { OnnxSeq2Seq(dir, threads) }
        val seq2seq = try {
            withContext(Dispatchers.IO) {
                TranslationModel.translator(model, direction, { File(dir, it).readBytes() }, onnx)
            }
        } catch (e: Exception) {
            onnx.close()
            throw e
        }
        DebugLog.i(TAG, "Loaded ${model.label} for ${direction.label} (${engine.label}, $threads threads)")
        return object : Loaded(System.currentTimeMillis() - started) {
            override suspend fun translate(text: String) = withContext(Dispatchers.Default) { seq2seq.translate(text) }

            override fun close() = onnx.close()
        }
    }

    private suspend fun loadCat(): Loaded {
        val started = System.currentTimeMillis()
        val file = lookupModels.file(LlmModels.CAT)
        val cat = withContext(Dispatchers.Default) {
            LlmRuntimes.translating().load(file, context.cacheDir, gpu = false)
        }
        DebugLog.i(TAG, "Loaded ${LlmModels.CAT.name} (llama.cpp, ${CatPrompt.THREADS} threads)")
        return object : Loaded(System.currentTimeMillis() - started) {
            override suspend fun translate(text: String) = cat.answer(text).single()

            override fun close() = cat.close()
        }
    }

    private suspend fun fetch(url: String, out: File, bytes: Long, sha256: String): File {
        if (out.length() == bytes) return out
        out.parentFile?.mkdirs()
        downloader.download(url, out) { _, _ -> }
        val ok = out.length() == bytes && withContext(Dispatchers.IO) { SpeakerModelStore.sha256(out) } == sha256
        if (!ok) {
            out.delete()
            throw IOException("${out.name} is damaged (size or SHA-256 doesn't match)")
        }
        return out
    }

    private companion object {
        const val TAG = "TranslationBenchmark"
        const val RSS_SAMPLE_MS = 250L
        const val MAX_THREADS = 4
        const val NANOS_PER_MS = 1_000_000L

        /** A sentence ML Kit translates once before timing, so its model load isn't counted as the first sentence. */
        val WARM_UP = mapOf("en" to "Hello.", "ja" to "こんにちは。")
    }
}
