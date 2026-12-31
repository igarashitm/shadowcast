package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Direction
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Variant

/**
 * What an ASR benchmark run is set to, remembered across restarts. The owner's reference file is
 * left out on purpose: it is gone when the app closes (#60).
 */
data class AsrBenchmarkSettings(
    /** Null runs ML Kit only. */
    val modelId: String? = AsrModels.ALL.first().id,
    /** Null until the list of audio is known; one that is gone falls back to the first in it. */
    val sourceId: String? = null,
    val minutes: Int = BenchmarkSources.MINUTES[1],
    /** Where in an episode the run starts (#60), unless a reference file sets it. */
    val startMinutes: Int = 0,
    /** How many FLEURS clips a run takes. */
    val clips: Int = Fleurs.CLIP_COUNTS.first(),
    val mlKit: Boolean = true,
    /** Also run ML Kit Advanced (Gemini Nano), where the device has it for the audio's language. */
    val mlKitAdvanced: Boolean = false,
) {
    /** With the default for every value this version of the app doesn't offer. */
    fun valid(): AsrBenchmarkSettings {
        val default = AsrBenchmarkSettings()
        return copy(
            modelId = if (modelId == null || AsrModels.of(modelId) != null) modelId else default.modelId,
            minutes = minutes.takeIf { it in BenchmarkSources.MINUTES } ?: default.minutes,
            startMinutes = startMinutes.takeIf { it in BenchmarkSources.START_MINUTES } ?: default.startMinutes,
            clips = clips.takeIf { it in Fleurs.CLIP_COUNTS } ?: default.clips,
        )
    }
}

/**
 * What an LLM lookup benchmark run is set to, remembered across restarts. [selected] are the models
 * a run asks, side by side ([GEMINI_ID] for Gemini Nano); [modelId] is the one Download and Delete
 * act on; [language] is the set of lookups (one of [LANGUAGES]).
 */
data class LlmBenchmarkSettings(
    val modelId: String = LlmModels.ALL.first().id,
    val selected: Set<String> = setOf(LlmModels.ALL.first().id),
    val gpu: Boolean = false,
    val language: String? = null,
) {
    /** With the default for every value this version of the app doesn't offer. */
    fun valid(): LlmBenchmarkSettings {
        val default = LlmBenchmarkSettings()
        return copy(
            modelId = if (LlmModels.of(modelId) != null) modelId else default.modelId,
            selected = selected.filter { it == GEMINI_ID || LlmModels.of(it) != null }.toSet()
                .ifEmpty { default.selected },
            language = language.takeIf { it in LANGUAGES },
        )
    }

    companion object {
        /** Gemini Nano's place in [selected]. */
        const val GEMINI_ID = "gemini-nano"

        /** An item's `LlmLookupBenchmark.Item.group` ("en-ja": English explained in Japanese) by label; null for all. */
        val LANGUAGES = mapOf(null to "All", "en" to "English", "ja" to "Japanese", "en-ja" to "EN → JA")
    }
}

/** What a translation benchmark run compares, remembered across restarts. */
data class TranslationBenchmarkSettings(
    val variants: Set<Variant> = TranslationBenchmark.DEFAULT_VARIANTS.toSet(),
    val directions: Set<Direction> = Direction.entries.toSet(),
    val fleursCount: Int = TranslationBenchmark.FLEURS_COUNTS[1],
    /** Only [TranslationBenchmark.LOOKUP_SENTENCES], which is English to Japanese, whatever [directions] says. */
    val lookupOnly: Boolean = false,
) {
    /** The directions a run has. */
    val runDirections: Set<Direction> get() = if (lookupOnly) setOf(Direction.EN_JA) else directions
}
