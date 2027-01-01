package io.github.igarashitm.shadowcast.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.dictionary.DictionaryPacks
import io.github.igarashitm.shadowcast.speaker.SpeakerModels

/**
 * One downloadable model's credit: what it is, who made it, its licence and where it comes from.
 * Only [use] is translated (#64); the credit, licence and source stay word for word as the
 * licences give them.
 */
data class ModelCredit(
    val title: String,
    @param:StringRes val use: Int,
    val credit: String,
    val licence: String,
    val source: String,
    /** The app's asset with the licence's full text, where it isn't a common one. */
    val licenceText: String? = null,
)

/**
 * The credits the downloaded models' licences ask for (#40): CC BY 4.0 requires naming the
 * authors and the licence, and saying the files were converted.
 */
val MODEL_CREDITS = listOf(
    ModelCredit(
        title = AsrModels.PARAKEET_LARGE.name,
        use = R.string.settings_credits_use_asr_large,
        credit = "By NVIDIA (huggingface.co/nvidia/parakeet-tdt-0.6b-v2). int8 ONNX conversion by sherpa-onnx " +
            "(k2-fsa, Apache-2.0).",
        licence = "CC BY 4.0 · creativecommons.org/licenses/by/4.0",
        source = "huggingface.co/" + AsrModels.PARAKEET_LARGE.repo,
    ),
    ModelCredit(
        title = AsrModels.PARAKEET_SMALL.name,
        use = R.string.settings_credits_use_asr_small,
        credit = "By NVIDIA (huggingface.co/nvidia/parakeet-tdt_ctc-110m). int8 ONNX conversion by sherpa-onnx " +
            "(k2-fsa, Apache-2.0).",
        licence = "CC BY 4.0 · creativecommons.org/licenses/by/4.0",
        source = "huggingface.co/" + AsrModels.PARAKEET_SMALL.repo,
    ),
    ModelCredit(
        title = "Wiktionary (English and Japanese dictionaries)",
        use = R.string.settings_credits_use_wiktionary,
        credit = "Definitions and examples from the English and Japanese Wiktionary, by their contributors; " +
            "extracted with wiktextract (kaikki.org), converted to SQLite and reduced (definitions, short " +
            "examples, inflected forms).",
        licence = "CC BY-SA 4.0 and GFDL · creativecommons.org/licenses/by-sa/4.0",
        source = "github.com/igarashitm/dictpack (releases)",
    ),
    ModelCredit(
        title = "JMdict (Japanese → English dictionary)",
        use = R.string.settings_credits_use_jmdict,
        credit = DictionaryPacks.JMDICT_ATTRIBUTION + " Converted to SQLite and reduced (spellings, readings, " +
            "parts of speech, English glosses).",
        licence = "CC BY-SA 4.0 · www.edrdg.org/edrdg/licence.html",
        source = "github.com/igarashitm/dictpack (releases)",
    ),
    ModelCredit(
        title = "English → Japanese dictionary (Wiktionary, JMdict)",
        use = R.string.settings_credits_use_en_ja,
        credit = "Japanese Wiktionary's English entries and English Wiktionary's Japanese translations, by " +
            "their contributors, extracted with wiktextract (kaikki.org); and JMdict looked up from its English " +
            "glosses: " + DictionaryPacks.JMDICT_ATTRIBUTION + " Merged, converted to SQLite and reduced; " +
            "each entry names its source.",
        licence = "CC BY-SA 4.0 and GFDL (Wiktionary) · CC BY-SA 4.0 (JMdict, www.edrdg.org/edrdg/licence.html)",
        source = "github.com/igarashitm/dictpack (releases)",
    ),
    ModelCredit(
        title = "Kuromoji with mecab-ipadic",
        use = R.string.settings_credits_use_kuromoji,
        credit = "Kuromoji by Atilika Inc. and contributors (Apache-2.0), with the mecab-ipadic-2.7.0 dictionary by " +
            "the Nara Institute of Science and Technology, whose entries largely come from ICOT Free Software. " +
            "Provided without any warranty.",
        licence = "Apache-2.0 (Kuromoji) · mecab-ipadic licence (NAIST, ICOT), notice in the app's assets",
        source = "github.com/atilika/kuromoji",
    ),
    ModelCredit(
        title = "Gemma 4 E2B",
        use = R.string.settings_credits_use_llm,
        credit = "By Google DeepMind (huggingface.co/google/gemma-4-E2B-it). LiteRT-LM conversion by " +
            "litert-community.",
        licence = "Apache-2.0 · www.apache.org/licenses/LICENSE-2.0",
        source = "huggingface.co/litert-community/gemma-4-E2B-it-litert-lm",
    ),
    ModelCredit(
        title = "Qwen3.5 0.8B",
        use = R.string.settings_credits_use_llm,
        credit = "By the Qwen team, Alibaba Cloud (huggingface.co/Qwen/Qwen3.5-0.8B). LiteRT-LM conversion by " +
            "litert-community.",
        licence = "Apache-2.0 · www.apache.org/licenses/LICENSE-2.0",
        source = "huggingface.co/litert-community/Qwen3.5-0.8B",
    ),
    ModelCredit(
        title = "LFM2.5 1.2B JP",
        use = R.string.settings_credits_use_japanese,
        credit = "By Liquid AI, Inc., GGUF file by the author. Runs on llama.cpp, Copyright (c) 2023-2026 The ggml " +
            "authors (github.com/ggml-org/llama.cpp), under the MIT licence.",
        licence = "LFM Open License v1.0",
        source = "huggingface.co/LiquidAI/LFM2.5-1.2B-JP-202606-GGUF",
        licenceText = LlmModels.LFM.licenceText,
    ),
    ModelCredit(
        title = "CAT-Translate 0.8B",
        use = R.string.settings_credits_use_translator,
        credit = "Copyright (c) 2026 CyberAgent AI Lab (huggingface.co/cyberagent/CAT-Translate-0.8b). GGUF " +
            "conversion by mmnga-o. Runs on llama.cpp.",
        licence = "MIT · opensource.org/license/mit",
        source = "huggingface.co/mmnga-o/CAT-Translate-0.8b-gguf",
    ),
    ModelCredit(
        title = SpeakerModels.DEFAULT.name,
        use = R.string.settings_credits_use_speakers,
        credit = SpeakerModels.DEFAULT.attribution,
        licence = "CC BY 4.0 · creativecommons.org/licenses/by/4.0",
        source = "github.com/k2-fsa/sherpa-onnx (speaker recognition models)",
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreditsScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_credits_title)) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(stringResource(R.string.settings_credits_back)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            Text(
                stringResource(R.string.settings_credits_intro),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp),
            )
            for (credit in MODEL_CREDITS) {
                HorizontalDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(credit.title, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(credit.use),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(credit.credit, style = MaterialTheme.typography.bodySmall)
                    Text(
                        stringResource(R.string.settings_credits_licence, credit.licence),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    credit.licenceText?.let { LicenceButton(credit.licence, it) }
                    Text(
                        stringResource(R.string.settings_credits_files, credit.source),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
