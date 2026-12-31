package io.github.igarashitm.shadowcast.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Direction
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Variant
import io.github.igarashitm.shadowcast.benchmark.TranslationModel

/** What the translation benchmark dialog can ask of [TranslationBenchmarkViewModel]. */
class TranslationBenchmarkActions(
    val onVariant: (Variant) -> Unit,
    val onDirection: (Direction) -> Unit,
    val onFleursCount: (Int) -> Unit,
    val onLookupOnly: (Boolean) -> Unit,
    val onDownload: (TranslationModel) -> Unit,
    val onLoad: (TranslationModel, List<Uri>) -> Unit,
    val onDelete: (TranslationModel) -> Unit,
    val onRun: () -> Unit,
    val onCancel: () -> Unit,
)

/**
 * The translation benchmark (#88): get the models (download M2M100, load the converted ElanMT
 * files), choose what to compare, run, copy the report.
 */
@Composable
fun TranslationBenchmarkDialog(
    state: TranslationBenchmarkState,
    actions: TranslationBenchmarkActions,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var loading by remember { mutableStateOf<TranslationModel?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        loading?.let { model -> if (uris.isNotEmpty()) actions.onLoad(model, uris) }
        loading = null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Translation benchmark") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Translates FLEURS sentences (scored with chrF), a written spoken set, the test podcast's " +
                        "script and sentences with an expression to look up, with ML Kit and on-device models, and " +
                        "reports speed and memory. ElanMT's files come from scripts/translation-models (see its " +
                        "README), CAT-Translate's from a conversion on a computer (#93); M2M100 downloads from " +
                        "Hugging Face. Close the player first: Parakeet is unloaded while it runs.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("Models", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                for (model in TranslationModel.entries) {
                    val missing = state.missing[model].orEmpty()
                    Text(
                        model.label + if (missing.isEmpty()) " ✓" else " (missing ${missing.joinToString()})",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    FlowRow {
                        if (missing.isNotEmpty() && model.downloadable) {
                            TextButton(enabled = !state.busy, onClick = { actions.onDownload(model) }) {
                                Text("Download ${model.downloadBytes / 1_000_000} MB")
                            }
                        }
                        if (missing.isNotEmpty() && !model.downloadable) {
                            TextButton(enabled = !state.busy, onClick = {
                                loading = model
                                picker.launch(arrayOf("*/*"))
                            }) { Text("Load model from file…") }
                        }
                        if (missing.size < model.files.size) {
                            TextButton(enabled = !state.busy, onClick = { actions.onDelete(model) }) { Text("Delete") }
                        }
                    }
                }
                Text("Compare", style = MaterialTheme.typography.labelMedium)
                FlowRow {
                    for (variant in TranslationBenchmark.VARIANTS) {
                        FilterChip(
                            selected = variant in state.settings.variants,
                            enabled = !state.busy,
                            onClick = { actions.onVariant(variant) },
                            label = { Text(variant.label) },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
                Text("Sentences", style = MaterialTheme.typography.labelMedium)
                FlowRow {
                    for ((only, label) in listOf(false to "All sets", true to "Lookup sentences only")) {
                        FilterChip(
                            selected = state.settings.lookupOnly == only,
                            enabled = !state.busy,
                            onClick = { actions.onLookupOnly(only) },
                            label = { Text(label) },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
                FlowRow {
                    for (direction in Direction.entries) {
                        FilterChip(
                            selected = direction in state.settings.runDirections,
                            enabled = !state.busy && !state.settings.lookupOnly,
                            onClick = { actions.onDirection(direction) },
                            label = { Text(direction.label) },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
                Text("FLEURS sentences per direction", style = MaterialTheme.typography.labelMedium)
                FlowRow {
                    for (count in TranslationBenchmark.FLEURS_COUNTS) {
                        FilterChip(
                            selected = state.settings.fleursCount == count,
                            enabled = !state.busy && !state.settings.lookupOnly,
                            onClick = { actions.onFleursCount(count) },
                            label = { Text("$count") },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
                state.status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    if (state.busy) {
                        OutlinedButton(onClick = actions.onCancel) { Text("Cancel") }
                    } else {
                        OutlinedButton(
                            onClick = actions.onRun,
                            enabled = TranslationBenchmark.runs(state.settings).isNotEmpty(),
                        ) { Text("Run") }
                    }
                    state.report?.let { report ->
                        TextButton(onClick = { copyToClipboard(context, report) }) { Text("Copy all") }
                    }
                }
                state.report?.let { report ->
                    SelectionContainer { Text(report, style = MaterialTheme.typography.bodySmall) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
