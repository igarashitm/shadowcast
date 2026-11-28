package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.data.RetranscriptionStatus

/** The re-transcription queue's state and actions, for the screens that start or cancel it. */
class Retranscription(
    val status: RetranscriptionStatus?,
    val onStart: (List<String>) -> Unit,
    val onCancel: () -> Unit,
)

/** What the queue is doing, with Cancel for the episodes still waiting. */
@Composable
fun RetranscriptionBanner(status: RetranscriptionStatus, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.padding(top = 4.dp)) {
        Text(status.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onCancel) { Text("Cancel") }
    }
}

/** Confirms re-transcribing [count] episodes, described by [what]. */
@Composable
fun RetranscribeDialog(count: Int, what: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Re-transcribe $count ${if (count == 1) "episode" else "episodes"}?") },
        text = {
            Text(
                "The $what are transcribed again on this device, one at a time while Shadowcast is open, " +
                    "and their translations and speaker labels are made again too. Each keeps its current " +
                    "transcript until its turn comes; Cancel stops the ones still waiting.",
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Re-transcribe") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
