package io.github.igarashitm.shadowcast.ui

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
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.dictionary.DictionaryPacks
import io.github.igarashitm.shadowcast.speaker.SpeakerModels

/** One downloadable model's credit: what it is, who made it, its licence and where it comes from. */
data class ModelCredit(val title: String, val use: String, val credit: String, val licence: String, val source: String)

/**
 * The credits the downloaded models' licences ask for (#40): CC BY 4.0 requires naming the
 * authors and the licence, and saying the files were converted.
 */
val MODEL_CREDITS = listOf(
    ModelCredit(
        title = AsrModels.PARAKEET_LARGE.name,
        use = "Speech recognition, High accuracy",
        credit = "By NVIDIA (huggingface.co/nvidia/parakeet-tdt-0.6b-v2). int8 ONNX conversion by sherpa-onnx " +
            "(k2-fsa, Apache-2.0).",
        licence = "CC BY 4.0 · creativecommons.org/licenses/by/4.0",
        source = "huggingface.co/" + AsrModels.PARAKEET_LARGE.repo,
    ),
    ModelCredit(
        title = AsrModels.PARAKEET_SMALL.name,
        use = "Speech recognition, Standard",
        credit = "By NVIDIA (huggingface.co/nvidia/parakeet-tdt_ctc-110m). int8 ONNX conversion by sherpa-onnx " +
            "(k2-fsa, Apache-2.0).",
        licence = "CC BY 4.0 · creativecommons.org/licenses/by/4.0",
        source = "huggingface.co/" + AsrModels.PARAKEET_SMALL.repo,
    ),
    ModelCredit(
        title = "Wiktionary (English and Japanese dictionaries)",
        use = "Offline dictionary entries in lookups (downloaded)",
        credit = "Definitions and examples from the English and Japanese Wiktionary, by their contributors; " +
            "extracted with wiktextract (kaikki.org), converted to SQLite and reduced (definitions, short " +
            "examples, inflected forms).",
        licence = "CC BY-SA 4.0 and GFDL · creativecommons.org/licenses/by-sa/4.0",
        source = "github.com/igarashitm/dictpack (releases)",
    ),
    ModelCredit(
        title = "JMdict (Japanese → English dictionary)",
        use = "Japanese lookups answered in English (downloaded)",
        credit = DictionaryPacks.JMDICT_ATTRIBUTION + " Converted to SQLite and reduced (spellings, readings, " +
            "parts of speech, English glosses).",
        licence = "CC BY-SA 4.0 · www.edrdg.org/edrdg/licence.html",
        source = "github.com/igarashitm/dictpack (releases)",
    ),
    ModelCredit(
        title = "Kuromoji with mecab-ipadic",
        use = "Japanese words in transcripts and lookups (bundled)",
        credit = "Kuromoji by Atilika Inc. and contributors (Apache-2.0), with the mecab-ipadic-2.7.0 dictionary by " +
            "the Nara Institute of Science and Technology, whose entries largely come from ICOT Free Software. " +
            "Provided without any warranty.",
        licence = "Apache-2.0 (Kuromoji) · mecab-ipadic licence (NAIST, ICOT), notice in the app's assets",
        source = "github.com/atilika/kuromoji",
    ),
    ModelCredit(
        title = SpeakerModels.DEFAULT.name,
        use = "Speaker labels",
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
                title = { Text("Model credits") },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Settings") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            Text(
                "Shadowcast downloads these models when you turn on what needs them, apart from the bundled " +
                    "Japanese dictionary. They run on your device.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp),
            )
            for (credit in MODEL_CREDITS) {
                HorizontalDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(credit.title, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        credit.use,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(credit.credit, style = MaterialTheme.typography.bodySmall)
                    Text("Licence: ${credit.licence}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Files: ${credit.source}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
