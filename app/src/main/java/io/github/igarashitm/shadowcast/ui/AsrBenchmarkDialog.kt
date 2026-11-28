package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.benchmark.BenchmarkSources

/** What the benchmark dialog can ask of [BenchmarkViewModel]. */
class BenchmarkActions(
    val onModel: (String?) -> Unit,
    val onSource: (String) -> Unit,
    val onMinutes: (Int) -> Unit,
    val onMlKit: (Boolean) -> Unit,
    val onDownload: () -> Unit,
    val onDelete: () -> Unit,
    val onRun: () -> Unit,
    val onCancel: () -> Unit,
)

/** The ASR benchmark (#40): choose a model and audio, download, run, copy the report. */
@Composable
fun AsrBenchmarkDialog(state: BenchmarkState, actions: BenchmarkActions, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val selected = state.models.firstOrNull { it.model.id == state.modelId }
    val source = state.sources.firstOrNull { it.id == state.sourceId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ASR benchmark") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Models are downloaded from Hugging Face on request (debug builds only). Close the player " +
                        "first, so its transcription doesn't compete for the CPU and ML Kit.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Choice(
                    label = "Model",
                    current =
                        selected?.let { "${it.model.name} (${it.model.summary})" + if (it.downloaded) " ✓" else "" }
                            ?: "ML Kit Basic only",
                    options = listOf<Pair<String?, String>>(null to "ML Kit Basic only") +
                        state.models.map {
                            it.model.id to
                                "${it.model.name} (${it.model.summary})" + if (it.downloaded) " ✓" else ""
                        },
                    onSelect = actions.onModel,
                )
                Choice(
                    label = "Audio",
                    current = source?.label ?: "No audio on this device",
                    options = state.sources.map { it.id to it.label },
                    onSelect = { id -> id?.let(actions.onSource) },
                )
                if (source != null && !source.isTestPodcast) {
                    FlowRow {
                        for (minutes in BenchmarkSources.MINUTES) {
                            FilterChip(
                                selected = state.minutes == minutes,
                                onClick = { actions.onMinutes(minutes) },
                                label = { Text("$minutes min") },
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = state.mlKit, onCheckedChange = actions.onMlKit)
                    Text("Also run ML Kit Basic on the same audio")
                }
                state.status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    when {
                        state.busy -> OutlinedButton(onClick = actions.onCancel) { Text("Cancel") }

                        selected != null && !selected.downloaded ->
                            OutlinedButton(onClick = actions.onDownload) {
                                Text("Download ${selected.model.bytes / 1_000_000} MB")
                            }

                        else -> OutlinedButton(
                            onClick = actions.onRun,
                            enabled = source != null && (selected != null || state.mlKit),
                        ) { Text("Run") }
                    }
                    if (!state.busy && selected?.downloaded == true) {
                        TextButton(onClick = actions.onDelete) { Text("Delete model") }
                    }
                    state.report?.let { report ->
                        TextButton(onClick = { copyToClipboard(context, report) }) { Text("Copy report") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun Choice(label: String, current: String, options: List<Pair<String?, String>>, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            TextButton(onClick = { open = true }) { Text(current) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for ((id, text) in options) {
                    DropdownMenuItem(text = { Text(text) }, onClick = {
                        open = false
                        onSelect(id)
                    })
                }
            }
        }
    }
}
