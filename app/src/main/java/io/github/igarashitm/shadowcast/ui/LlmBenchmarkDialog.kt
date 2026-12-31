package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.benchmark.LlmLookupBenchmarkRunner

/** What the LLM benchmark dialog can ask of [LlmBenchmarkViewModel]. */
class LlmBenchmarkActions(
    val onModel: (String) -> Unit,
    val onGpu: (Boolean) -> Unit,
    val onLanguage: (String?) -> Unit,
    val onDownload: () -> Unit,
    val onDelete: () -> Unit,
    val onRun: () -> Unit,
    val onCancel: () -> Unit,
)

/** The LLM lookup benchmark (#43): choose a model, download it, run the fixed lookups, copy the report. */
@Composable
fun LlmBenchmarkDialog(state: LlmBenchmarkState, actions: LlmBenchmarkActions, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val selected = state.models.firstOrNull { it.first.id == state.modelId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("LLM lookup benchmark") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Asks a small model 20 English and 10 Japanese lookups with the app's grounded prompt. " +
                        "Models are downloaded from Hugging Face on request (debug builds only). Close the " +
                        "player first: Parakeet is unloaded and transcription waits while it runs.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "Models (tap to add or remove; answers come side by side)",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
                for ((model, downloaded) in state.models) {
                    FilterChip(
                        selected = model.id in state.selected,
                        enabled = !state.busy,
                        onClick = { actions.onModel(model.id) },
                        label = { Text("${model.name} (${model.summary})" + if (downloaded) " ✓" else "") },
                    )
                }
                if (state.geminiAvailable) {
                    FilterChip(
                        selected = LlmBenchmarkViewModel.GEMINI_ID in state.selected,
                        enabled = !state.busy,
                        onClick = { actions.onModel(LlmBenchmarkViewModel.GEMINI_ID) },
                        label = { Text(LlmLookupBenchmarkRunner.GEMINI_LABEL) },
                    )
                }
                Text("Lookups", style = MaterialTheme.typography.labelMedium)
                FlowRow {
                    for ((language, label) in listOf(
                        null to "All",
                        "en" to "English",
                        "ja" to "Japanese",
                        "en-ja" to "EN → JA",
                    )) {
                        FilterChip(
                            selected = state.language == language,
                            enabled = !state.busy,
                            onClick = { actions.onLanguage(language) },
                            label = { Text(label) },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = state.gpu, onCheckedChange = actions.onGpu, enabled = !state.busy)
                    Text("Use the GPU")
                }
                state.status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    when {
                        state.busy -> OutlinedButton(onClick = actions.onCancel) { Text("Cancel") }

                        selected != null && !selected.second && selected.first.id in state.selected -> OutlinedButton(
                            onClick = actions.onDownload,
                        ) {
                            Text("Download ${selected.first.bytes / 1_000_000} MB")
                        }

                        else -> OutlinedButton(
                            onClick = actions.onRun,
                            enabled = state.selected.isNotEmpty() &&
                                state.models.none { (model, downloaded) -> model.id in state.selected && !downloaded },
                        ) { Text("Run") }
                    }
                    if (!state.busy && selected?.second == true) {
                        TextButton(onClick = actions.onDelete) { Text("Delete model") }
                    }
                    state.report?.let { report ->
                        TextButton(onClick = { copyToClipboard(context, report) }) { Text("Copy report") }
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
