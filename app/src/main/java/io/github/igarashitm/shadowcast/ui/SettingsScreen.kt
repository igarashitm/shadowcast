package io.github.igarashitm.shadowcast.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.RadioButton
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
import io.github.igarashitm.shadowcast.asr.AsrModel
import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.asr.Engine
import io.github.igarashitm.shadowcast.asr.ModelAdvisor
import io.github.igarashitm.shadowcast.data.RetranscriptionStatus
import io.github.igarashitm.shadowcast.dictionary.DictionaryPacks
import io.github.igarashitm.shadowcast.dictionary.DictionaryStore
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.settings.Settings
import io.github.igarashitm.shadowcast.speaker.ModelChoice
import io.github.igarashitm.shadowcast.speaker.ModelState
import io.github.igarashitm.shadowcast.speaker.SpeakerModels
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: Settings,
    onChange: ((Settings) -> Settings) -> Unit,
    exportMessage: String?,
    onExportOpml: (Uri) -> Unit,
    speakerModels: SpeakerModelsState,
    parakeetModels: ParakeetModelsState,
    dictionaries: DictionariesState,
    retranscription: EngineRetranscription,
    onBack: () -> Unit,
) {
    var showCredits by remember { mutableStateOf(false) }
    if (showCredits) {
        BackHandler { showCredits = false }
        CreditsScreen(onBack = { showCredits = false })
        return
    }
    var confirmEngine by remember { mutableStateOf<Pair<String?, Int>?>(null) }
    val dictionaryPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(dictionaries.onLoad)
    }
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(speakerModels.onImport)
    }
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
            SectionTitle("Study language")
            ChoiceRow(
                title = "Language you're studying",
                value = Languages.STUDY.firstOrNull { it == settings.studyLanguage } ?: Languages.ENGLISH,
                options = Languages.STUDY,
                label = Languages::nativeName,
                onSelect = { language -> onChange { it.copy(studyLanguage = language) } },
            )
            Text(
                "The default language filter when searching and browsing podcasts, and the spoken language of " +
                    "opened files and of podcasts whose feed doesn't say. A podcast's own language can be changed " +
                    "on its page (⋮ › Language).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            HorizontalDivider()
            SectionTitle("Transcription")
            ChoiceRow(
                title = "Engine",
                value = settings.engine,
                options = Engine.entries,
                label = { it.label },
                onSelect = { engine -> onChange { it.copy(engine = engine) } },
            )
            Text(
                "Automatic uses Gemini Nano's recognizer where the device has it, otherwise Parakeet once a model " +
                    "is downloaded, and the built-in Basic recognizer until then. Parakeet only supports English; " +
                    "episodes in other languages use ML Kit in their language. Everything runs on your device. " +
                    "Applies to new transcriptions; use Re-transcribe in the player to redo an episode.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            for (model in AsrModels.PARAKEET) {
                val state = parakeetModels.states[model.id] ?: ModelState.Missing
                val recommended = if (model == parakeetModels.advice.model) " (recommended)" else ""
                ModelRow(
                    title = "Parakeet: ${modelTitle(model)}$recommended",
                    detail = modelDetail(model) + " · downloaded from Hugging Face",
                    selected = settings.parakeetModel == model.id,
                    state = state,
                    onSelect = { parakeetModels.onChoose(model) },
                    action = if (state is ModelState.Ready) {
                        "Delete" to { parakeetModels.onDelete(model) }
                    } else {
                        "Download" to { parakeetModels.onDownload(model) }
                    },
                )
            }
            Text(
                parakeetModels.advice.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            HorizontalDivider()
            SectionTitle("On-device AI")
            SwitchRow(
                title = "Use Gemini Nano for lookups if available",
                subtitle = "Off: explain words the way a device without Gemini Nano does.",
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
            SectionTitle("Dictionaries")
            Text(
                "Offline dictionaries answer lookups at once, with or without Gemini Nano. Each is downloaded " +
                    "once; lookups stay on your device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            for (pack in DictionaryPacks.ALL) {
                val state = dictionaries.states[pack.id] ?: ModelState.Missing
                ModelRow(
                    title = pack.name,
                    detail = dictionaryDetail(
                        pack.bytes,
                        dictionaries.releases[pack.id]?.takeIf {
                            state is ModelState.Ready
                        },
                    ),
                    selected = state is ModelState.Ready,
                    state = state,
                    onSelect = {},
                    action = if (state is ModelState.Ready) {
                        "Delete" to { dictionaries.onDelete(pack.id) }
                    } else {
                        "Download" to { dictionaries.onDownload(pack.id) }
                    },
                )
            }
            SwitchRow(
                title = "Update dictionaries automatically",
                subtitle = "About once a month, on Wi-Fi: installed packs follow their sources (Wiktionary, JMdict).",
                checked = settings.dictionaryAutoUpdate,
                onChange = { on -> onChange { it.copy(dictionaryAutoUpdate = on) } },
            )
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextButton(onClick = dictionaries.onCheckNow) { Text("Check now") }
                TextButton(onClick = {
                    dictionaryPicker.launch(arrayOf("*/*"))
                }) { Text("Load dictionary pack from file…") }
            }
            HorizontalDivider()
            SectionTitle("Speaker labels")
            SwitchRow(
                title = "Label speakers in on-device transcripts",
                subtitle = "Tells voices apart (Speaker 1, Speaker 2…; tap a name to rename) with a speaker model " +
                    "that runs on your device. Applies to new transcriptions; Re-transcribe redoes an episode.",
                checked = settings.speakerLabels,
                onChange = { on -> onChange { it.copy(speakerLabels = on) } },
            )
            ModelRow(
                title = "Default model",
                detail = SpeakerModels.DEFAULT.name + " · about 27 MB, downloaded from GitHub (sherpa-onnx)",
                selected = settings.speakerModel == ModelChoice.Default,
                state = speakerModels.default,
                onSelect = { onChange { it.copy(speakerModel = ModelChoice.Default) } },
                action = "Download" to speakerModels.onDownload,
            )
            ModelRow(
                title = "Your own model file",
                detail = "A sherpa-onnx speaker embedding model (.onnx) you downloaded yourself, e.g. one licensed " +
                    "for personal use only. It is copied into the app and never leaves your device.",
                selected = settings.speakerModel == ModelChoice.Custom,
                state = speakerModels.custom,
                onSelect = { onChange { it.copy(speakerModel = ModelChoice.Custom) } },
                action = if (speakerModels.custom is ModelState.Ready) {
                    "Remove" to speakerModels.onRemoveCustom
                } else {
                    "Choose file…" to { modelPicker.launch(arrayOf("*/*")) }
                },
            )
            Text(
                SpeakerModels.DEFAULT.attribution,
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
            if (retranscription.engines.isNotEmpty() || retranscription.status != null) {
                HorizontalDivider()
                SectionTitle("Re-transcribe")
                for (entry in retranscription.engines) {
                    val (engine, count) = entry
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { confirmEngine = entry }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text("Made with ${engineName(engine)}…", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "$count downloaded ${if (count == 1) "episode" else "episodes"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                retranscription.status?.let {
                    RetranscriptionBanner(it, retranscription.onCancel, Modifier.padding(horizontal = 16.dp))
                }
            }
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
            HorizontalDivider()
            SectionTitle("About")
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { showCredits = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text("Model credits", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Who made the speech and speaker models, and their licences.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    confirmEngine?.let { (engine, count) ->
        RetranscribeDialog(
            count = count,
            what = "downloaded episodes transcribed with ${engineName(engine)}",
            onConfirm = {
                confirmEngine = null
                retranscription.onStart(engine)
            },
            onDismiss = { confirmEngine = null },
        )
    }
}

/** Re-transcribing by engine: the engines with their episode counts, and the queue, from the view models. */
class EngineRetranscription(
    val engines: List<Pair<String?, Int>>,
    val status: RetranscriptionStatus?,
    val onStart: (String?) -> Unit,
    val onCancel: () -> Unit,
)

private fun engineName(engine: String?): String = engine ?: "an earlier version (engine not recorded)"

/** A dictionary pack's size, and which release is installed and since when. */
private fun dictionaryDetail(bytes: Long, installed: DictionaryStore.InstalledPack?): String =
    "${bytes / 1_000_000} MB download" + (
        installed?.let { r ->
            " · installed: ${r.release ?: "from a file"}, " +
                DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(r.installedAt))
        } ?: ""
        )

/** Dictionary pack states and actions, from `SettingsViewModel` (#50). */
class DictionariesState(
    val states: Map<String, ModelState>,
    val releases: Map<String, DictionaryStore.InstalledPack>,
    val onCheckNow: () -> Unit,
    val onDownload: (String) -> Unit,
    val onDelete: (String) -> Unit,
    val onLoad: (Uri) -> Unit,
)

/** Parakeet model status, this device's recommendation and actions, from `SettingsViewModel`. */
class ParakeetModelsState(
    val states: Map<String, ModelState>,
    val advice: ModelAdvisor.Advice,
    val onChoose: (AsrModel) -> Unit,
    val onDownload: (AsrModel) -> Unit,
    val onDelete: (AsrModel) -> Unit,
)

/** Speaker model status and actions, from `SettingsViewModel`. */
class SpeakerModelsState(
    val default: ModelState,
    val custom: ModelState,
    val onDownload: () -> Unit,
    val onImport: (Uri) -> Unit,
    val onRemoveCustom: () -> Unit,
)

@Composable
private fun ModelRow(
    title: String,
    detail: String,
    selected: Boolean,
    state: ModelState,
    onSelect: () -> Unit,
    action: Pair<String, () -> Unit>,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onSelect).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val (status, isError) = when (state) {
                ModelState.Missing -> "Not on this device" to false

                is ModelState.Downloading -> {
                    val total = state.total
                    (if (total != null && total > 0) "Downloading ${100 * state.bytes / total}%" else "Copying…") to
                        false
                }

                is ModelState.Ready -> "Ready" to false

                is ModelState.Failed -> state.message to true
            }
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
        val (label, run) = action
        val busy = state is ModelState.Downloading
        val showAction = state !is ModelState.Ready || label == "Remove" || label == "Delete"
        if (showAction) TextButton(onClick = run, enabled = !busy) { Text(label) }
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
