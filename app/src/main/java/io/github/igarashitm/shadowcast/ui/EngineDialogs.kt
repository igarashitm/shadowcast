package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.asr.AsrModel
import io.github.igarashitm.shadowcast.asr.AsrModels

/** What the user calls a Parakeet model: "High accuracy" or "Standard". */
fun modelTitle(model: AsrModel): String = if (model == AsrModels.PARAKEET_LARGE) "High accuracy" else "Standard"

/** Size and what the model is good at, for the prompt and Settings. */
fun modelDetail(model: AsrModel): String = "${model.bytes / 1_000_000} MB · " +
    if (model == AsrModels.PARAKEET_LARGE) {
        "best with names, numbers and punctuation; uses about 1 GB of memory while transcribing"
    } else {
        "about three times faster and needs less memory; writes numbers as words"
    }

/** The first-use prompt (#40): download a Parakeet model, with this device's recommendation. */
@Composable
fun ModelOfferDialog(offer: ModelOffer, onChoose: (AsrModel) -> Unit, onDecline: () -> Unit) {
    var selected by remember(offer) { mutableStateOf(offer.recommended) }
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text("Better transcripts on this device") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Parakeet recognizes speech much more accurately than the built-in recognizer, and it runs on " +
                        "your device too. Its model is downloaded once from Hugging Face; your audio never leaves " +
                        "the device. This episode is transcribed with the built-in recognizer meanwhile.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                for (model in offer.models) {
                    Row(
                        Modifier.fillMaxWidth().clickable { selected = model }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = model == selected, onClick = { selected = model })
                        Column(Modifier.padding(start = 8.dp)) {
                            val recommended = if (model == offer.recommended) " (recommended)" else ""
                            Text(modelTitle(model) + recommended, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                modelDetail(model),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Text(
                    offer.reason + " You can switch models in Settings › Transcription.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onChoose(selected) }) { Text("Download") } },
        dismissButton = { TextButton(onClick = onDecline) { Text("Not now") } },
    )
}

/** A note about the transcription engine, with a switch to the smaller model when it helps. */
@Composable
fun EngineNoteRow(note: EngineNote, onUseSmaller: () -> Unit, onDismiss: () -> Unit) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(note.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        Row {
            if (note.offersSmallerModel) TextButton(onClick = onUseSmaller) { Text("Use Standard") }
            TextButton(onClick = onDismiss) { Text("Dismiss") }
        }
    }
}
