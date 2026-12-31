package io.github.igarashitm.shadowcast.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.igarashitm.shadowcast.benchmark.AsrBenchmarkSettings
import io.github.igarashitm.shadowcast.benchmark.LlmBenchmarkSettings
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmarkSettings

/** Remembers what the Debug screen's benchmarks were last set to, apart from the app's own [Settings]. */
class BenchmarkSettingsStore(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("benchmarks", Context.MODE_PRIVATE))

    var asr: AsrBenchmarkSettings
        get() {
            val default = AsrBenchmarkSettings()
            return AsrBenchmarkSettings(
                modelId = prefs.getString("asrModel", default.modelId)?.ifEmpty { null },
                sourceId = prefs.getString("asrSource", null),
                minutes = prefs.getInt("asrMinutes", default.minutes),
                startMinutes = prefs.getInt("asrStart", default.startMinutes),
                clips = prefs.getInt("asrClips", default.clips),
                mlKit = prefs.getBoolean("asrMlKit", default.mlKit),
                mlKitAdvanced = prefs.getBoolean("asrMlKitAdvanced", default.mlKitAdvanced),
            ).valid()
        }
        set(value) = prefs.edit {
            // Empty for "ML Kit only", since a missing value means the default model.
            putString("asrModel", value.modelId.orEmpty())
            putString("asrSource", value.sourceId)
            putInt("asrMinutes", value.minutes)
            putInt("asrStart", value.startMinutes)
            putInt("asrClips", value.clips)
            putBoolean("asrMlKit", value.mlKit)
            putBoolean("asrMlKitAdvanced", value.mlKitAdvanced)
        }

    var llm: LlmBenchmarkSettings
        get() {
            val default = LlmBenchmarkSettings()
            return LlmBenchmarkSettings(
                modelId = prefs.getString("llmModel", null) ?: default.modelId,
                selected = prefs.getStringSet("llmSelected", null)?.toSet() ?: default.selected,
                gpu = prefs.getBoolean("llmGpu", default.gpu),
                language = prefs.getString("llmLanguage", null),
            ).valid()
        }
        set(value) = prefs.edit {
            putString("llmModel", value.modelId)
            putStringSet("llmSelected", value.selected)
            putBoolean("llmGpu", value.gpu)
            putString("llmLanguage", value.language)
        }

    var translation: TranslationBenchmarkSettings
        get() {
            val default = TranslationBenchmarkSettings()
            val variants = prefs.getStringSet("translationVariants", null).orEmpty()
            val directions = prefs.getStringSet("translationDirections", null).orEmpty()
            return TranslationBenchmarkSettings(
                variants = TranslationBenchmark.VARIANTS.filter {
                    it.label in variants
                }.toSet().ifEmpty { default.variants },
                directions = default.directions.filter { it.name in directions }.toSet().ifEmpty { default.directions },
                fleursCount = prefs.getInt("translationFleurs", default.fleursCount)
                    .takeIf { it in TranslationBenchmark.FLEURS_COUNTS } ?: default.fleursCount,
                lookupOnly = prefs.getBoolean("translationLookupOnly", default.lookupOnly),
            )
        }
        set(value) = prefs.edit {
            putStringSet("translationVariants", value.variants.map { it.label }.toSet())
            putStringSet("translationDirections", value.directions.map { it.name }.toSet())
            putInt("translationFleurs", value.fleursCount)
            putBoolean("translationLookupOnly", value.lookupOnly)
        }
}
