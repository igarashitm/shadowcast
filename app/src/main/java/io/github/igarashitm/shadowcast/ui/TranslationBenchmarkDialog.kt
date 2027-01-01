package io.github.igarashitm.shadowcast.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Direction
import io.github.igarashitm.shadowcast.benchmark.TranslationBenchmark.Variant
import io.github.igarashitm.shadowcast.benchmark.TranslationModel
import kotlinx.coroutines.launch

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
    val onDownloadCat: () -> Unit = {},
    val onDeleteCat: () -> Unit = {},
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
            WithMoreBelow {
                Text(
                    "Translates FLEURS sentences (scored with chrF), a written spoken set, the test podcast's " +
                        "script and sentences with an expression to look up, with ML Kit and on-device models, and " +
                        "reports speed and memory. ElanMT's files come from scripts/translation-models (see its " +
                        "README); the others download from Hugging Face. Close the player first: Parakeet is unloaded while it runs.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("Models", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                for (model in TranslationModel.entries) {
                    ModelLine(
                        model,
                        state.missing[model].orEmpty(),
                        busy = state.busy,
                        actions = actions,
                        onLoad = {
                            loading = model
                            picker.launch(arrayOf("*/*"))
                        },
                    )
                }
                CatLine(state.catReady, state.busy, actions.onDownloadCat, actions.onDeleteCat)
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

/** One benchmark model on one line where it fits: its name, whether it's ready, and what can be done about it. */
@Composable
private fun ModelLine(
    model: TranslationModel,
    missing: List<String>,
    busy: Boolean,
    actions: TranslationBenchmarkActions,
    onLoad: () -> Unit,
) {
    FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically) {
        val status = when {
            missing.isEmpty() -> "ready ✓"
            missing.size == model.files.size -> "not loaded"
            else -> "missing ${missing.joinToString()}"
        }
        Text("${model.label}: $status", style = MaterialTheme.typography.bodySmall)
        if (missing.isNotEmpty() && model.downloadable) {
            TextButton(enabled = !busy, onClick = { actions.onDownload(model) }) {
                Text("Download ${model.downloadBytes / 1_000_000} MB")
            }
        }
        if (missing.isNotEmpty() && !model.downloadable) {
            TextButton(enabled = !busy, onClick = onLoad) { Text("Load model from file…") }
        }
        if (missing.size < model.files.size) {
            TextButton(enabled = !busy, onClick = { actions.onDelete(model) }) { Text("Delete") }
        }
    }
}

/** CAT-Translate, which the lookups' model store keeps (#93): [ready] or not, or null where it can't run. */
@Composable
private fun CatLine(ready: Boolean?, busy: Boolean, onDownload: () -> Unit, onDelete: () -> Unit) {
    val model = LlmModels.CAT
    FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically) {
        val status = when (ready) {
            true -> "ready ✓"
            false -> "not loaded"
            null -> "can't run on this device"
        }
        Text("${model.name} en→ja: $status", style = MaterialTheme.typography.bodySmall)
        if (ready == false) {
            TextButton(enabled = !busy, onClick = onDownload) {
                Text("Download ${model.downloadBytes / 1_000_000} MB")
            }
        }
        if (ready == true) TextButton(enabled = !busy, onClick = onDelete) { Text("Delete") }
    }
}

/**
 * A dialog's scrolling [content] that says so: while there is more to see, a line under it stays in
 * view and scrolls on when tapped. On a tablet in landscape the dialog ended at a heading and looked complete.
 */
@Composable
private fun WithMoreBelow(content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    Column {
        Column(Modifier.weight(1f, fill = false).verticalScroll(scroll), content = content)
        if (scroll.canScrollForward) {
            HorizontalDivider()
            TextButton(
                onClick = { scope.launch { scroll.animateScrollBy(scroll.viewportSize * PAGE) } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("▼ More below") }
        }
    }
}

/** How much of the visible part one tap on "More below" scrolls by. */
private const val PAGE = 0.8f
