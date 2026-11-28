package io.github.igarashitm.shadowcast.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.settings.Settings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: Settings,
    onChange: ((Settings) -> Settings) -> Unit,
    exportMessage: String?,
    onExportOpml: (Uri) -> Unit,
    onBack: () -> Unit,
) {
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri ->
        uri?.let(onExportOpml)
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Library") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionTitle("Feeds")
            ChoiceRow(
                title = "Check for new episodes",
                value = settings.refreshHours,
                options = Settings.REFRESH_HOURS,
                label = { if (it == 1) "Every hour" else "Every $it hours" },
                onSelect = { hours -> onChange { it.copy(refreshHours = hours) } },
            )
            SwitchRow(
                title = "Check on Wi-Fi only",
                subtitle = "Feeds are small; this mostly matters on tight data plans.",
                checked = settings.refreshUnmeteredOnly,
                onChange = { on -> onChange { it.copy(refreshUnmeteredOnly = on) } },
            )
            HorizontalDivider()
            SectionTitle("On-device AI")
            SwitchRow(
                title = "Use Gemini Nano if available",
                subtitle = "Off: transcribe with the Basic recognizer and don't use Gemini Nano for lookups. " +
                    "Applies to new transcriptions; use Re-transcribe in the player to redo an episode.",
                checked = settings.useGeminiNano,
                onChange = { on -> onChange { it.copy(useGeminiNano = on) } },
            )
            ChoiceRow(
                title = "Lookup language",
                value = LookupLanguage.of(settings.lookupLanguage),
                options = LookupLanguage.ALL,
                label = { it.displayName },
                onSelect = { language -> onChange { it.copy(lookupLanguage = language.code) } },
            )
            Text(
                "Gemini Nano explains in English; other languages are translated on your device. Each " +
                    "language's translation model (about 30 MB) is downloaded from Google the first time.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            HorizontalDivider()
            SectionTitle("Up Next")
            SwitchRow(
                title = "Add new downloads to Up Next",
                subtitle = null,
                checked = settings.queueNewDownloads,
                onChange = { on -> onChange { it.copy(queueNewDownloads = on) } },
            )
            SwitchRow(
                title = "Transcribe Up Next ahead",
                subtitle = "While Shadowcast is open, transcribe the next two downloaded episodes so their " +
                    "transcripts are ready. Uses battery; on-device transcription only runs with the app open.",
                checked = settings.transcribeAhead,
                onChange = { on -> onChange { it.copy(transcribeAhead = on) } },
            )
            SwitchRow(
                title = "Continue with Up Next",
                subtitle = "When an episode ends, play the next one. A phrase loop keeps you where you are.",
                checked = settings.continueWithQueue,
                onChange = { on -> onChange { it.copy(continueWithQueue = on) } },
            )
            HorizontalDivider()
            SectionTitle("Downloads")
            SwitchRow(
                title = "Download automatically on Wi-Fi only",
                subtitle = "Downloads you start yourself use any connection.",
                checked = settings.downloadUnmeteredOnly,
                onChange = { on -> onChange { it.copy(downloadUnmeteredOnly = on) } },
            )
            ChoiceRow(
                title = "Storage limit for automatic downloads",
                value = settings.storageLimitGb,
                options = Settings.STORAGE_LIMITS_GB,
                label = { it?.let { gb -> "$gb GB" } ?: "No limit" },
                onSelect = { gb -> onChange { it.copy(storageLimitGb = gb) } },
            )
            ChoiceRow(
                title = "Remove played downloads",
                value = settings.deletePlayedAfterDays,
                options = Settings.DELETE_PLAYED_DAYS,
                label = {
                    when (it) {
                        null -> "Never"
                        1 -> "After a day"
                        7 -> "After a week"
                        else -> "After $it days"
                    }
                },
                onSelect = { days -> onChange { it.copy(deletePlayedAfterDays = days) } },
            )
            Text(
                "Transcripts are kept when a download is removed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            HorizontalDivider()
            SectionTitle("Subscriptions")
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { exporter.launch("shadowcast-subscriptions.opml") }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text("Export as OPML…", style = MaterialTheme.typography.bodyLarge)
                Text(
                    exportMessage ?: "A file other podcast apps can import, for backup or moving.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun <T> ChoiceRow(title: String, value: T, options: List<T>, label: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Column(Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(label(value), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (option in options) {
                DropdownMenuItem(text = { Text(label(option)) }, onClick = {
                    open = false
                    onSelect(option)
                })
            }
        }
    }
}
