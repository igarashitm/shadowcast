package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import io.github.igarashitm.shadowcast.lookup.LookupLanguage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LookupSheet(lookup: Lookup, onLanguage: (LookupLanguage) -> Unit, onDismiss: () -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "“${lookup.expression}”",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    TextButton(onClick = { choosing = true }) { Text(lookup.language.displayName) }
                    DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                        for (language in LookupLanguage.ALL) {
                            DropdownMenuItem(text = { Text(language.displayName) }, onClick = {
                                choosing = false
                                if (language != lookup.language) onLanguage(language)
                            })
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            when (val status = lookup.status) {
                LookupStatus.Loading -> {
                    Text("Asking Gemini Nano…", style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }

                LookupStatus.DownloadingModel -> {
                    Text("Downloading Gemini Nano (first time only)…", style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }

                is LookupStatus.DownloadingTranslation -> {
                    Text(
                        "Downloading the ${status.language} translation model (first time only, about 30 MB)…",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }

                is LookupStatus.Answer -> {
                    SelectionContainer { Text(status.text, style = MaterialTheme.typography.bodyLarge) }
                    if (!status.done) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }

                is LookupStatus.Unavailable -> SelectionContainer {
                    Text(
                        status.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}
