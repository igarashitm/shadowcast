package io.github.igarashitm.shadowcast.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import io.github.igarashitm.shadowcast.benchmark.Fleurs
import io.github.igarashitm.shadowcast.language.Languages

/** What the benchmark dialog can ask of [BenchmarkViewModel]. */
class BenchmarkActions(
    val onModel: (String?) -> Unit,
    val onSource: (String) -> Unit,
    val onMinutes: (Int) -> Unit,
    val onStartMinutes: (Int) -> Unit,
    val onClips: (Int) -> Unit,
    val onLoadReference: (Uri) -> Unit,
    val onClearReference: () -> Unit,
    val onSaveDraft: (Uri, Int) -> Unit,
    val onSpeakerReport: () -> Unit,
    val onMlKit: (Boolean) -> Unit,
    val onMlKitAdvanced: (Boolean) -> Unit = {},
    val onDownload: () -> Unit,
    val onDelete: () -> Unit,
    val onRun: () -> Unit,
    val onCancel: () -> Unit,
)

/** The ASR benchmark (#40): choose a model and audio, download, run, copy the report. */
@Composable
fun AsrBenchmarkDialog(state: BenchmarkState, actions: BenchmarkActions, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val selected = state.models.firstOrNull { it.model.id == state.settings.modelId }
    val source = state.sources.firstOrNull { it.id == state.settings.sourceId }
    val referencePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(actions.onLoadReference)
    }
    var draftEngine by remember { mutableStateOf(0) }
    val draftSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let { actions.onSaveDraft(it, draftEngine) }
    }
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
                    enabled = !state.busy,
                )
                Choice(
                    label = "Audio",
                    current = source?.label ?: "No audio on this device",
                    options = state.sources.map { it.id to it.label },
                    onSelect = { id -> id?.let(actions.onSource) },
                    enabled = !state.busy,
                )
                if (source?.isFleurs == true) {
                    Text(
                        "Clips (16 kHz read sentences; the test audio is a 449 MB download)",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    FlowRow {
                        for (count in Fleurs.CLIP_COUNTS) {
                            FilterChip(
                                selected = state.settings.clips == count,
                                enabled = !state.busy,
                                onClick = { actions.onClips(count) },
                                label = { Text("$count") },
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                    }
                }
                if (source?.isEpisode == true) {
                    if (!state.referenceSetsSpan) {
                        Text("Start at", style = MaterialTheme.typography.labelMedium)
                        FlowRow {
                            for (minutes in BenchmarkSources.START_MINUTES) {
                                FilterChip(
                                    selected = state.settings.startMinutes == minutes,
                                    enabled = !state.busy,
                                    onClick = { actions.onStartMinutes(minutes) },
                                    label = { Text("$minutes:00") },
                                    modifier = Modifier.padding(end = 8.dp),
                                )
                            }
                        }
                        Text("Length", style = MaterialTheme.typography.labelMedium)
                        FlowRow {
                            for (minutes in BenchmarkSources.MINUTES) {
                                FilterChip(
                                    selected = state.settings.minutes == minutes,
                                    enabled = !state.busy,
                                    onClick = { actions.onMinutes(minutes) },
                                    label = { Text("$minutes min") },
                                    modifier = Modifier.padding(end = 8.dp),
                                )
                            }
                        }
                    }
                    Text(
                        state.referenceFile?.let { "Reference file: $it" }
                            ?: "Reference: the publisher's transcript if any. You can also pick your own text file; " +
                            "it's read where it is and never copied.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    FlowRow {
                        TextButton(onClick = { referencePicker.launch(arrayOf("text/*")) }, enabled = !state.busy) {
                            Text(if (state.referenceFile == null) "Reference file…" else "Another file…")
                        }
                        if (state.referenceFile != null) {
                            TextButton(onClick = actions.onClearReference, enabled = !state.busy) { Text("No file") }
                        }
                        if (state.referenceHasSpeakers) {
                            TextButton(onClick = actions.onSpeakerReport, enabled = !state.busy) {
                                Text("Speaker report")
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = state.settings.mlKit, onCheckedChange = actions.onMlKit, enabled = !state.busy)
                    Text("Also run ML Kit Basic on the same audio")
                }
                if (state.advancedLanguages.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = state.settings.mlKitAdvanced,
                            onCheckedChange = actions.onMlKitAdvanced,
                            enabled = !state.busy,
                        )
                        Text(
                            "Also run ML Kit Advanced (Gemini Nano), for " +
                                state.advancedLanguages.sorted().joinToString {
                                    Languages.recognizerLocale(it).toLanguageTag()
                                } +
                                " audio",
                        )
                    }
                }
                state.running?.let { Text("Running: $it", style = MaterialTheme.typography.bodyMedium) }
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
                            enabled = state.canRun,
                        ) { Text("Run") }
                    }
                    if (!state.busy && selected?.downloaded == true) {
                        TextButton(onClick = actions.onDelete) { Text("Delete model") }
                    }
                    state.report?.let { report ->
                        TextButton(onClick = { copyToClipboard(context, report) }) { Text("Copy report") }
                    }
                }
                if (!state.busy && state.draftEngines.isNotEmpty()) {
                    Text(
                        "Save an engine's output as a draft reference to correct:",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    FlowRow {
                        for ((i, engine) in state.draftEngines.withIndex()) {
                            TextButton(onClick = {
                                draftEngine = i
                                draftSaver.launch("reference-draft.txt")
                            }) { Text(engine) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun Choice(
    label: String,
    current: String,
    options: List<Pair<String?, String>>,
    onSelect: (String?) -> Unit,
    enabled: Boolean,
) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            TextButton(onClick = { open = true }, enabled = enabled) { Text(current) }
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
