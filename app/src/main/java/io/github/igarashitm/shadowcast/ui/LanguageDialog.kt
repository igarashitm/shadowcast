package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.language.Languages

/**
 * Chooses the language a podcast's episodes or an opened file are in (#59): [defaultLabel]
 * (follow the feed, or the study language) or one of the study languages. Changing it affects new
 * transcriptions, lookups and translation; existing transcripts stay until re-transcribed.
 */
@Composable
fun LanguageDialog(current: String?, defaultLabel: String, onChoose: (String?) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.player_spoken_language)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.player_spoken_language_text),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                val choices = listOf<String?>(null) + Languages.STUDY
                for (choice in choices) {
                    Row(
                        Modifier.fillMaxWidth().clickable { onChoose(choice) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice == current, onClick = { onChoose(choice) })
                        Text(choice?.let(Languages::nativeName) ?: defaultLabel, Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } },
    )
}
