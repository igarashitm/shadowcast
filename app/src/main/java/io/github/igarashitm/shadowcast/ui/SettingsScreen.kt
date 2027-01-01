package io.github.igarashitm.shadowcast.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.ai.LlmChoice
import io.github.igarashitm.shadowcast.ai.LlmModel
import io.github.igarashitm.shadowcast.ai.LlmModels
import io.github.igarashitm.shadowcast.asr.AsrModel
import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.asr.Engine
import io.github.igarashitm.shadowcast.asr.ModelAdvisor
import io.github.igarashitm.shadowcast.data.QueueMode
import io.github.igarashitm.shadowcast.data.RetranscriptionStatus
import io.github.igarashitm.shadowcast.dictionary.DictionaryPackInfo
import io.github.igarashitm.shadowcast.dictionary.DictionaryPacks
import io.github.igarashitm.shadowcast.dictionary.DictionaryStore
import io.github.igarashitm.shadowcast.dictionary.PackUse
import io.github.igarashitm.shadowcast.dictionary.PackUses
import io.github.igarashitm.shadowcast.feed.AppleCharts
import io.github.igarashitm.shadowcast.feed.Directory
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.settings.Settings
import io.github.igarashitm.shadowcast.speaker.ModelChoice
import io.github.igarashitm.shadowcast.speaker.ModelFailure
import io.github.igarashitm.shadowcast.speaker.ModelState
import io.github.igarashitm.shadowcast.speaker.SpeakerModels
import io.github.igarashitm.shadowcast.transcript.Shadowing
import java.util.Locale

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
    onDeviceModels: OnDeviceModelsState? = null,
    sync: SyncSettingsState? = null,
    directories: List<Directory> = emptyList(),
    onApplyQueueModeToAll: (QueueMode) -> Unit = {},
) {
    var showCredits by remember { mutableStateOf(false) }
    if (showCredits) {
        BackHandler { showCredits = false }
        CreditsScreen(onBack = { showCredits = false })
        return
    }
    dictionaries.offers.firstOrNull()?.let { pack ->
        DictionaryPackOfferDialog(pack, onDownload = dictionaries.onAcceptOffer, onNotNow = dictionaries.onDeclineOffer)
    }
    var confirmEngine by remember { mutableStateOf<Pair<String?, Int>?>(null) }
    var applyQueueMode by remember { mutableStateOf<QueueMode?>(null) }
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(speakerModels.onImport)
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri ->
        uri?.let(onExportOpml)
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(stringResource(R.string.settings_back_to_library)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionTitle(stringResource(R.string.settings_section_feeds))
            ChoiceRow(
                title = stringResource(R.string.settings_refresh_title),
                value = settings.refreshHours,
                options = Settings.REFRESH_HOURS,
                label = { pluralStringResource(R.plurals.settings_refresh_every, it, it) },
                onSelect = { hours -> onChange { it.copy(refreshHours = hours) } },
            )
            SwitchRow(
                title = stringResource(R.string.settings_refresh_wifi_title),
                subtitle = stringResource(R.string.settings_refresh_wifi_summary),
                checked = settings.refreshUnmeteredOnly,
                onChange = { on -> onChange { it.copy(refreshUnmeteredOnly = on) } },
            )
            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_study_language))
            ChoiceRow(
                title = stringResource(R.string.settings_study_language_title),
                value = Languages.STUDY.firstOrNull { it == settings.studyLanguage } ?: Languages.ENGLISH,
                options = Languages.STUDY,
                label = { Languages.nativeName(it) },
                onSelect = { language -> onChange { it.copy(studyLanguage = language) } },
            )
            Text(
                stringResource(R.string.settings_study_language_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_transcription))
            ChoiceRow(
                title = stringResource(R.string.settings_engine_title),
                value = settings.engine,
                options = Engine.options(settings.debugMenu),
                label = { it.label },
                onSelect = { engine -> onChange { it.copy(engine = engine) } },
            )
            Text(
                stringResource(R.string.settings_engine_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            for (model in AsrModels.PARAKEET) {
                val state = parakeetModels.states[model.id] ?: ModelState.Missing
                val titleRes = if (model == ModelAdvisor.RECOMMENDED) {
                    R.string.settings_parakeet_model_recommended
                } else {
                    R.string.settings_parakeet_model
                }
                ModelRow(
                    title = stringResource(titleRes, modelTitle(model)),
                    detail = stringResource(R.string.settings_parakeet_detail, modelDetail(model)),
                    selected = settings.parakeetModel == model.id,
                    state = state,
                    onSelect = { parakeetModels.onChoose(model) },
                    action = if (state is ModelState.Ready) {
                        ModelAction(stringResource(R.string.common_delete), whenReady = true) {
                            parakeetModels.onDelete(model)
                        }
                    } else {
                        ModelAction(stringResource(R.string.common_download)) { parakeetModels.onDownload(model) }
                    },
                )
            }
            Text(
                modelAdvice(parakeetModels.caution),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_lookups))
            ChoiceRow(
                title = stringResource(R.string.settings_lookup_language_title),
                value = LookupLanguage.of(settings.lookupLanguage),
                options = LookupLanguage.ALL,
                label = { it.displayName },
                onSelect = { language ->
                    dictionaries.onChooseLookupLanguage?.invoke(language.code)
                        ?: onChange { it.copy(lookupLanguage = language.code) }
                },
            )
            Text(
                stringResource(R.string.settings_lookup_language_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Subheading(stringResource(R.string.settings_lookups_in_context))
            SwitchRow(
                title = stringResource(R.string.settings_gemini_lookups_title),
                subtitle = stringResource(R.string.settings_gemini_lookups_summary),
                checked = settings.useGeminiNano,
                onChange = { on -> onChange { it.copy(useGeminiNano = on) } },
            )
            onDeviceModels?.let { OnDeviceModels(settings, onChange, it) }
            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_dictionaries))
            Text(
                stringResource(R.string.settings_dictionaries_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            for (pack in DictionaryPacks.ALL) {
                val state = dictionaries.states[pack.id] ?: ModelState.Missing
                val use = PackUses.of(
                    pack,
                    LookupLanguage.ALL.map { it.code },
                    dictionaries.contentLanguages,
                    settings.lookupLanguage,
                )
                ModelRow(
                    title = pack.name,
                    detail = dictionaryDetail(
                        pack.bytes,
                        dictionaries.releases[pack.id]?.takeIf {
                            state is ModelState.Ready
                        },
                    ) + "\n" + packUse(use),
                    selected = state is ModelState.Ready,
                    state = state,
                    onSelect = {},
                    choosable = false,
                    action = if (state is ModelState.Ready) {
                        ModelAction(stringResource(R.string.common_delete), whenReady = true) {
                            dictionaries.onDelete(pack.id)
                        }
                    } else {
                        ModelAction(stringResource(R.string.common_download)) { dictionaries.onDownload(pack.id) }
                    },
                )
            }
            SwitchRow(
                title = stringResource(R.string.settings_dictionary_auto_update_title),
                subtitle = stringResource(R.string.settings_dictionary_auto_update_summary),
                checked = settings.dictionaryAutoUpdate,
                onChange = { on -> onChange { it.copy(dictionaryAutoUpdate = on) } },
            )
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextButton(onClick = dictionaries.onCheckNow) {
                    Text(stringResource(R.string.settings_dictionary_check_now))
                }
            }
            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_speakers))
            SwitchRow(
                title = stringResource(R.string.settings_speaker_labels_title),
                subtitle = stringResource(R.string.settings_speaker_labels_summary),
                checked = settings.speakerLabels,
                onChange = { on -> onChange { it.copy(speakerLabels = on) } },
            )
            ModelRow(
                title = stringResource(R.string.settings_speaker_default_model),
                detail = stringResource(R.string.settings_speaker_default_detail, SpeakerModels.DEFAULT.name),
                selected = settings.speakerModel == ModelChoice.Default,
                state = speakerModels.default,
                onSelect = { onChange { it.copy(speakerModel = ModelChoice.Default) } },
                action = ModelAction(stringResource(R.string.common_download), run = speakerModels.onDownload),
            )
            ModelRow(
                title = stringResource(R.string.settings_speaker_custom_model),
                detail = stringResource(R.string.settings_speaker_custom_detail),
                selected = settings.speakerModel == ModelChoice.Custom,
                state = speakerModels.custom,
                onSelect = { onChange { it.copy(speakerModel = ModelChoice.Custom) } },
                action = if (speakerModels.custom is ModelState.Ready) {
                    ModelAction(
                        stringResource(R.string.common_remove),
                        whenReady = true,
                        run = speakerModels.onRemoveCustom,
                    )
                } else {
                    ModelAction(stringResource(R.string.settings_speaker_choose_file)) {
                        modelPicker.launch(arrayOf("*/*"))
                    }
                },
            )
            Text(
                SpeakerModels.DEFAULT.attribution,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_up_next))
            SwitchRow(
                title = stringResource(R.string.settings_queue_downloads_title),
                subtitle = null,
                checked = settings.queueNewDownloads,
                onChange = { on -> onChange { it.copy(queueNewDownloads = on) } },
            )
            NewPodcastQueueMode(settings.newPodcastQueueMode) { mode ->
                onChange { it.copy(newPodcastQueueMode = mode) }
                applyQueueMode = mode
            }
            SwitchRow(
                title = stringResource(R.string.settings_transcribe_ahead_title),
                subtitle = stringResource(R.string.settings_transcribe_ahead_summary),
                checked = settings.transcribeAhead,
                onChange = { on -> onChange { it.copy(transcribeAhead = on) } },
            )
            SwitchRow(
                title = stringResource(R.string.settings_continue_queue_title),
                subtitle = stringResource(R.string.settings_continue_queue_summary),
                checked = settings.continueWithQueue,
                onChange = { on -> onChange { it.copy(continueWithQueue = on) } },
            )
            HandsFree(settings, onChange)
            if (retranscription.engines.isNotEmpty() || retranscription.status != null) {
                HorizontalDivider()
                SectionTitle(stringResource(R.string.settings_section_retranscribe))
                for (entry in retranscription.engines) {
                    val (engine, count) = entry
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { confirmEngine = entry }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(
                            stringResource(R.string.settings_retranscribe_made_with, engineName(engine)),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            pluralStringResource(R.plurals.settings_retranscribe_count, count, count),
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
            SectionTitle(stringResource(R.string.settings_section_downloads))
            SwitchRow(
                title = stringResource(R.string.settings_download_wifi_title),
                subtitle = stringResource(R.string.settings_download_wifi_summary),
                checked = settings.downloadUnmeteredOnly,
                onChange = { on -> onChange { it.copy(downloadUnmeteredOnly = on) } },
            )
            ChoiceRow(
                title = stringResource(R.string.settings_storage_limit_title),
                value = settings.storageLimitGb,
                options = Settings.STORAGE_LIMITS_GB,
                label = {
                    if (it == null) {
                        stringResource(R.string.settings_storage_no_limit)
                    } else {
                        stringResource(R.string.settings_storage_limit_gb, it)
                    }
                },
                onSelect = { gb -> onChange { it.copy(storageLimitGb = gb) } },
            )
            ChoiceRow(
                title = stringResource(R.string.settings_delete_played_title),
                value = settings.deletePlayedAfterDays,
                options = Settings.DELETE_PLAYED_DAYS,
                label = {
                    when (it) {
                        null -> stringResource(R.string.settings_delete_played_never)
                        1 -> stringResource(R.string.settings_delete_played_day)
                        7 -> stringResource(R.string.settings_delete_played_week)
                        else -> pluralStringResource(R.plurals.settings_delete_played_days, it, it)
                    }
                },
                onSelect = { days -> onChange { it.copy(deletePlayedAfterDays = days) } },
            )
            Text(
                stringResource(R.string.settings_delete_played_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (directories.isNotEmpty()) {
                HorizontalDivider()
                SectionTitle(stringResource(R.string.settings_section_search))
                Text(
                    stringResource(R.string.settings_search_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                ChoiceRow(
                    title = stringResource(R.string.settings_charts_region),
                    value = settings.chartsRegion,
                    options = listOf("") + AppleCharts.COUNTRIES,
                    label = { code ->
                        if (code.isEmpty()) {
                            stringResource(
                                R.string.settings_charts_region_automatic,
                                Locale("", AppleCharts.countryFor(settings.studyLanguage).uppercase()).displayCountry,
                            )
                        } else {
                            Locale("", code.uppercase()).displayCountry
                        }
                    },
                    onSelect = { code -> onChange { it.copy(chartsRegion = code) } },
                )
                for (directory in directories) {
                    SwitchRow(
                        title = directory.displayName,
                        subtitle = stringResource(directorySummary(directory)),
                        checked = directory.name !in settings.disabledDirectories,
                        onChange = { on ->
                            onChange {
                                it.copy(
                                    disabledDirectories = if (on) {
                                        it.disabledDirectories - directory.name
                                    } else {
                                        it.disabledDirectories + directory.name
                                    },
                                )
                            }
                        },
                    )
                }
            }
            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_subscriptions))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { exporter.launch("shadowcast-subscriptions.opml") }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(stringResource(R.string.settings_export_opml), style = MaterialTheme.typography.bodyLarge)
                Text(
                    exportMessage ?: stringResource(R.string.settings_export_opml_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (sync != null) {
                HorizontalDivider()
                SectionTitle(stringResource(R.string.settings_section_sync))
                SyncSection(sync)
            }
            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_about))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { showCredits = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(stringResource(R.string.settings_credits), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.settings_credits_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_debug))
            SwitchRow(
                title = stringResource(R.string.settings_debug_menu_title),
                subtitle = stringResource(R.string.settings_debug_menu_summary),
                checked = settings.debugMenu,
                onChange = { on -> onChange { it.copy(debugMenu = on) } },
            )
        }
    }
    applyQueueMode?.let { mode ->
        ApplyQueueModeDialog(
            mode = mode,
            onApply = {
                applyQueueMode = null
                onApplyQueueModeToAll(mode)
            },
            onDismiss = { applyQueueMode = null },
        )
    }
    confirmEngine?.let { (engine, count) ->
        RetranscribeDialog(
            count = count,
            what = stringResource(R.string.settings_retranscribe_what, engineName(engine)),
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

@Composable
private fun engineName(engine: String?): String = engine ?: stringResource(R.string.settings_engine_unrecorded)

/** A dictionary pack's size, and which release is installed and since when. */
@Composable
private fun dictionaryDetail(bytes: Long, installed: DictionaryStore.InstalledPack?): String {
    val size = stringResource(
        R.string.settings_dictionary_size,
        stringResource(R.string.common_megabytes, Formats.megabytes(bytes)),
    )
    if (installed == null) return size
    val release = installed.release ?: stringResource(R.string.settings_dictionary_from_file)
    return size + stringResource(R.string.common_separator) +
        stringResource(R.string.settings_dictionary_installed, release, Formats.date(installed.installedAt))
}

/** What [use] says a dictionary pack is for, and whether the current languages use it, as one or two lines. */
@Composable
private fun packUse(use: PackUse): String {
    val episodes = PlayerText.languageName(use.episodes)
    val lookups = use.lookups.joinToString(stringResource(R.string.common_list_separator)) {
        PlayerText.languageName(it)
    }
    val phrase = if (use.translatedFallback) {
        R.string.settings_dictionary_used_for_fallback
    } else {
        R.string.settings_dictionary_used_for
    }
    val usedFor = stringResource(phrase, episodes, lookups)
    return if (use.usedNow) usedFor else usedFor + "\n" + stringResource(R.string.settings_dictionary_not_used)
}

/** A model row's button; [whenReady] keeps it shown once the model is on the device (Delete, Remove). */
private class ModelAction(val label: String, val whenReady: Boolean = false, val run: () -> Unit)

/** [failure] in the device's language; an underlying error's own message stays as it is. */
@Composable
private fun failureText(failure: ModelFailure): String = when (failure) {
    is ModelFailure.SpeakerDownload -> stringResource(R.string.settings_model_speaker_download_failed, failure.detail)
    is ModelFailure.Download -> stringResource(R.string.settings_model_download_failed, failure.name, failure.detail)
    ModelFailure.NotSpeakerModel -> stringResource(R.string.settings_model_not_speaker_model)
    ModelFailure.NotSaved -> stringResource(R.string.settings_model_not_saved)
    is ModelFailure.Unusable -> failure.detail ?: stringResource(R.string.settings_model_unusable)
}

/** Dictionary pack states and actions, from `SettingsViewModel` (#50). */
class DictionariesState(
    val states: Map<String, ModelState>,
    val releases: Map<String, DictionaryStore.InstalledPack>,
    val onCheckNow: () -> Unit,
    val onDownload: (String) -> Unit,
    val onDelete: (String) -> Unit,
    /** The languages the library is in, for saying which packs are used ([PackUses]). */
    val contentLanguages: Set<String> = emptySet(),
    /** Missing bilingual packs to ask about after choosing a lookup language (#82); the first is shown. */
    val offers: List<DictionaryPackInfo> = emptyList(),
    val onChooseLookupLanguage: ((String) -> Unit)? = null,
    val onAcceptOffer: () -> Unit = {},
    val onDeclineOffer: () -> Unit = {},
)

/** Pause to repeat (#66): on or off, the gap after each phrase, replaying it twice, the tone. */
@Composable
private fun HandsFree(settings: Settings, onChange: ((Settings) -> Settings) -> Unit) {
    SwitchRow(
        title = stringResource(R.string.player_pause_to_repeat),
        subtitle = stringResource(R.string.settings_pause_to_repeat_summary),
        checked = settings.shadowing,
        onChange = { on -> onChange { it.copy(shadowing = on) } },
    )
    ChoiceRow(
        title = stringResource(R.string.settings_pause_to_repeat_gap),
        value = settings.shadowingGap,
        options = Shadowing.Gap.entries,
        label = { gap ->
            when (gap) {
                Shadowing.Gap.SHORTER -> stringResource(R.string.settings_pause_to_repeat_gap_factor, "0.75")
                Shadowing.Gap.SAME -> stringResource(R.string.settings_pause_to_repeat_gap_factor, "1")
                Shadowing.Gap.LONGER -> stringResource(R.string.settings_pause_to_repeat_gap_factor, "1.5")
                Shadowing.Gap.FIXED_3S -> pluralStringResource(R.plurals.settings_pause_to_repeat_gap_fixed, 3, 3)
                Shadowing.Gap.FIXED_5S -> pluralStringResource(R.plurals.settings_pause_to_repeat_gap_fixed, 5, 5)
            }
        },
        onSelect = { gap -> onChange { it.copy(shadowingGap = gap) } },
    )
    SwitchRow(
        title = stringResource(R.string.settings_pause_to_repeat_twice),
        subtitle = stringResource(R.string.settings_pause_to_repeat_twice_summary),
        checked = settings.shadowingTwice,
        onChange = { on -> onChange { it.copy(shadowingTwice = on) } },
    )
    SwitchRow(
        title = stringResource(R.string.settings_pause_to_repeat_tone),
        subtitle = stringResource(R.string.settings_pause_to_repeat_tone_summary),
        checked = settings.shadowingTone,
        onChange = { on -> onChange { it.copy(shadowingTone = on) } },
    )
}

/** On-device lookup models (#43): their states, this device's advice and actions, from `SettingsViewModel`. */
class OnDeviceModelsState(
    val states: Map<String, ModelState>,
    val advice: LlmChoice.Advice,
    val onChoose: (LlmModel) -> Unit,
    val onDownload: (LlmModel) -> Unit,
    val onDelete: (LlmModel) -> Unit,
    /** Whether this device can run the model that explains English in Japanese (#93). */
    val canExplainInJapanese: Boolean = false,
)

/**
 * "An on-device model (beta)" and, when it's on, the general models to choose from:
 * one for every language, the device's advice marked (#43); then the one for Japanese lookups.
 */
@Composable
private fun OnDeviceModels(
    settings: Settings,
    onChange: ((Settings) -> Settings) -> Unit,
    models: OnDeviceModelsState,
) {
    SwitchRow(
        title = stringResource(R.string.settings_on_device_llm_title),
        subtitle = stringResource(R.string.settings_on_device_llm_summary),
        checked = settings.onDeviceLlm,
        onChange = { on -> onChange { it.copy(onDeviceLlm = on) } },
    )
    if (!settings.onDeviceLlm) return
    val chosen = settings.onDeviceLlmModel.ifEmpty { models.advice.model.id }
    for (model in LlmModels.OFFERED.filter { it.role == LlmModel.Role.DEFAULT || it.role == LlmModel.Role.LIGHT }) {
        val state = models.states[model.id] ?: ModelState.Missing
        ModelRow(
            title = if (model == models.advice.model) {
                stringResource(R.string.settings_llm_model_recommended, model.name)
            } else {
                model.name
            },
            detail = stringResource(
                R.string.settings_llm_model_detail,
                stringResource(R.string.common_megabytes, Formats.megabytes(model.downloadBytes)),
                model.licence,
            ),
            selected = chosen == model.id,
            state = state,
            onSelect = { models.onChoose(model) },
            action = if (state is ModelState.Ready) {
                ModelAction(stringResource(R.string.common_delete), whenReady = true) { models.onDelete(model) }
            } else {
                ModelAction(stringResource(R.string.common_download)) { models.onDownload(model) }
            },
        )
    }
    Text(
        stringResource(
            when (models.advice.reason) {
                LlmChoice.Reason.FITS -> R.string.settings_llm_advice_fits
                LlmChoice.Reason.LOW_MEMORY -> R.string.settings_llm_advice_low_memory
                LlmChoice.Reason.SLOW -> R.string.settings_llm_advice_slow
            },
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
    if (models.canExplainInJapanese) JapaneseModel(models)
}

/** The model that explains English in Japanese (#93): nothing to choose, only its licence and download. */
@Composable
private fun JapaneseModel(models: OnDeviceModelsState) {
    val model = LlmModels.LFM
    val state = models.states[model.id] ?: ModelState.Missing
    Subheading(stringResource(R.string.settings_llm_japanese_title))
    Text(
        stringResource(R.string.settings_llm_japanese_summary),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    ModelRow(
        title = model.name,
        detail = stringResource(
            R.string.settings_llm_model_detail,
            stringResource(R.string.common_megabytes, Formats.megabytes(model.downloadBytes)),
            model.licence,
        ),
        selected = false,
        state = state,
        onSelect = {},
        action = if (state is ModelState.Ready) {
            ModelAction(stringResource(R.string.common_delete), whenReady = true) { models.onDelete(model) }
        } else {
            ModelAction(stringResource(R.string.common_download)) { models.onDownload(model) }
        },
        choosable = false,
    )
    model.licenceText?.let { LicenceButton(model.licence, it, Modifier.padding(horizontal = 4.dp)) }
}

/** Parakeet model status, a caution about the larger one and actions, from `SettingsViewModel`. */
class ParakeetModelsState(
    val states: Map<String, ModelState>,
    val caution: ModelAdvisor.Caution?,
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
    action: ModelAction,
    choosable: Boolean = true,
) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = choosable, onClick = onSelect)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (choosable) {
            RadioButton(selected = selected, onClick = onSelect)
        } else {
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val (status, isError) = when (state) {
                ModelState.Missing -> stringResource(R.string.settings_model_missing) to false

                is ModelState.Downloading -> {
                    val total = state.total
                    val text = if (total != null && total > 0) {
                        stringResource(R.string.settings_model_downloading, 100 * state.bytes / total)
                    } else {
                        stringResource(R.string.settings_model_copying)
                    }
                    text to false
                }

                is ModelState.Ready -> stringResource(R.string.settings_model_ready) to false

                is ModelState.Failed -> failureText(state.reason) to true
            }
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
        val busy = state is ModelState.Downloading
        val showAction = state !is ModelState.Ready || action.whenReady
        if (showAction) TextButton(onClick = action.run, enabled = !busy) { Text(action.label) }
    }
}

private fun directorySummary(directory: Directory): Int = when (directory) {
    Directory.Apple -> R.string.settings_search_apple
    Directory.Fyyd -> R.string.settings_search_fyyd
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

/** A small heading inside a section, for a group of rows. */
@Composable
private fun Subheading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp),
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
private fun <T> ChoiceRow(
    title: String,
    value: T,
    options: List<T>,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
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

/** Where a new subscription's downloads join Up Next (#78), as on a podcast's own page. */
@Composable
private fun NewPodcastQueueMode(mode: QueueMode, onChoose: (QueueMode) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.settings_new_podcast_queue_title), style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(R.string.settings_new_podcast_queue_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row {
            for ((choice, label) in QUEUE_MODE_LABELS) {
                FilterChip(
                    selected = mode == choice,
                    onClick = { if (choice != mode) onChoose(choice) },
                    label = { Text(stringResource(label)) },
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }
    }
}

/** Offers to give the podcasts already followed the new default too, instead of changing them silently. */
@Composable
private fun ApplyQueueModeDialog(mode: QueueMode, onApply: () -> Unit, onDismiss: () -> Unit) {
    val label = QUEUE_MODE_LABELS.first { it.first == mode }.second
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_new_podcast_queue_apply_title)) },
        text = { Text(stringResource(R.string.settings_new_podcast_queue_apply_text, stringResource(label))) },
        confirmButton = {
            TextButton(onClick = onApply) { Text(stringResource(R.string.settings_new_podcast_queue_apply_all)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_new_podcast_queue_only_new)) }
        },
    )
}
