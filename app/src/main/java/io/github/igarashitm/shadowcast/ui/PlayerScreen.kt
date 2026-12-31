package io.github.igarashitm.shadowcast.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.audio.PlaybackSpeeds
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.language.LanguageFeatures
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.language.Words
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.transcript.AdSpan
import io.github.igarashitm.shadowcast.transcript.PublisherTranscript
import io.github.igarashitm.shadowcast.transcript.TranscriptFollow
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptSource
import io.github.igarashitm.shadowcast.transcript.TranscriptView
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import io.github.igarashitm.shadowcast.transcript.WordBox
import io.github.igarashitm.shadowcast.transcript.WordSelection
import io.github.igarashitm.shadowcast.transcript.isHeard
import io.github.igarashitm.shadowcast.transcript.startsSpeakerTurn
import io.github.igarashitm.shadowcast.transcript.wordAt
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

private const val REWIND_MS = 3_000L
private val WORD_FONT_SIZE = 20.sp

/**
 * How much phrases already heard (#80) are dimmed: "heard", not "disabled", as they're re-read for
 * shadowing. The theme's text at 65% keeps 5:1 contrast or more on its background in light and
 * dark themes.
 */
private const val HEARD_ALPHA = 0.65f

/**
 * Whether a phrase is shown dimmed as already heard. Dimming is only an alpha, which tests can't
 * read, so the row says it here; accessibility services don't read custom keys.
 */
internal val Heard = SemanticsPropertyKey<Boolean>("Heard")
internal var SemanticsPropertyReceiver.heard by Heard

/** What the player's Details and Up Next pages show and do, from the library's view model. */
internal class PlayerPages(
    val podcastTitle: String?,
    val chapters: ChaptersState?,
    val queue: List<Episode>,
    val transcribingAhead: String?,
    val upNext: UpNextActions,
)

/** The player's pages, in pager order. */
private enum class PlayerPage(@param:StringRes val label: Int) {
    Details(R.string.player_page_details),
    Transcript(R.string.player_page_transcript),
    UpNext(R.string.library_tab_up_next),
}

/**
 * The full player: a top bar and the playback controls around three pages, Details, Transcript
 * and Up Next, which a tab row and horizontal swipes move between. Every opening of the player
 * starts on the transcript. [onShowDebug] is null while the debug menu is off, which also hides
 * the live debug panel.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerScreen(
    state: PlayerState,
    vm: ShadowcastViewModel,
    pages: PlayerPages,
    onShowDebug: (() -> Unit)?,
    onShowSettings: () -> Unit = {},
    /** The Debug-only "Ask Gemini" test (#89), or null where it isn't offered (release builds). */
    askGemini: AskGeminiSetup? = null,
) {
    val packStates by vm.dictionaryStates.collectAsStateWithLifecycle()
    val debugMode by DebugLog.enabled.collectAsStateWithLifecycle()
    val debug = debugMode && onShowDebug != null
    val llmStates by vm.llmStates.collectAsStateWithLifecycle()
    val shadowing by vm.shadowing.collectAsStateWithLifecycle()
    val repeatGap by vm.repeatGap.collectAsStateWithLifecycle()
    val transcriptView = TranscriptView.of(
        state.segments,
        state.words,
        state.positionMs,
        playing = state.isPlaying,
        selecting = state.selection != null,
        hold = (state.sync == SyncState.Syncing && state.source == TranscriptSource.PUBLISHER) || state.textOnly,
    )
    var menuOpen by remember { mutableStateOf(false) }
    var choosingTranslation by remember { mutableStateOf(false) }
    var choosingLanguage by remember { mutableStateOf(false) }
    if (choosingLanguage) {
        LanguageDialog(
            current = state.episode?.languageOverride,
            defaultLabel = stringResource(R.string.player_study_language),
            onChoose = { language ->
                choosingLanguage = false
                vm.setFileLanguage(language)
            },
            onDismiss = { choosingLanguage = false },
        )
    }
    state.modelOffer?.let { offer ->
        ModelOfferDialog(offer, onChoose = vm::chooseParakeetModel, onDecline = vm::declineParakeetModel)
    }
    state.packOffers.firstOrNull()?.let { pack ->
        DictionaryPackOfferDialog(pack, onDownload = vm::acceptPackOffer, onNotNow = vm::declinePackOffer)
    }
    if (choosingTranslation) {
        TranslationDialog(
            current = state.translation?.language,
            spoken = state.language,
            onChoose = { language ->
                choosingTranslation = false
                vm.setTranscriptTranslation(language)
            },
            onDismiss = { choosingTranslation = false },
        )
    }

    // ML Kit GenAI only runs in the foreground, so keep the screen on while transcribing or playing.
    val view = LocalView.current
    val keepOn = state.isPlaying || state.status is TranscriptStatus.Transcribing ||
        state.status is TranscriptStatus.DownloadingModel || state.status is TranscriptStatus.Preparing
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    TextButton(onClick = vm::minimizePlayer) { Text(stringResource(R.string.player_back_to_library)) }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        state.episode?.artworkUrl?.let { Artwork(it, 32.dp, Modifier.padding(end = 8.dp)) }
                        Text(
                            state.episode?.title.orEmpty(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { menuOpen = true }) { Text("⋮") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.player_pause_to_repeat)) },
                            trailingIcon = { Checkbox(checked = shadowing, onCheckedChange = null) },
                            onClick = {
                                menuOpen = false
                                vm.toggleShadowing()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                val current = state.translation?.language?.displayName
                                Text(
                                    current?.let { stringResource(R.string.player_translate_current, it) }
                                        ?: stringResource(R.string.player_translate),
                                )
                            },
                            onClick = {
                                menuOpen = false
                                choosingTranslation = true
                            },
                        )
                        val menu = PlayerMenu.of(state)
                        if (menu.language) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            R.string.player_language_current,
                                            Languages.nativeName(state.language),
                                        ),
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    choosingLanguage = true
                                },
                            )
                        }
                        menu.sourceSwitch?.let { switch ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            when (switch.label) {
                                                PlayerMenu.Label.ShowPublisher ->
                                                    R.string.player_show_publisher_transcript

                                                PlayerMenu.Label.ShowDevice -> R.string.player_show_device_transcript

                                                PlayerMenu.Label.TranscribeOnDevice ->
                                                    R.string.player_transcribe_on_device_instead
                                            },
                                        ),
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    vm.setTranscriptSource(switch.to)
                                },
                            )
                        }
                        if (menu.retranscribe) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.player_retranscribe_on_device)) },
                                onClick = {
                                    menuOpen = false
                                    vm.retranscribe()
                                },
                            )
                        }
                        if (onShowDebug != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.player_debug_log)) },
                                onClick = {
                                    menuOpen = false
                                    onShowDebug()
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column {
                Transport(
                    state,
                    TransportActions(
                        seek = vm::seek,
                        toggleLoop = vm::toggleLoop,
                        previousPhrase = vm::previousPhrase,
                        rewind = { vm.rewind(REWIND_MS) },
                        togglePlay = vm::togglePlay,
                        nextPhrase = vm::nextPhrase,
                        setSpeed = vm::setSpeed,
                    ),
                    repeatGap = repeatGap,
                )
            }
        },
    ) { padding ->
        val pagerState = rememberPagerState(initialPage = PlayerPage.Transcript.ordinal) { PlayerPage.entries.size }
        val scope = rememberCoroutineScope()
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
                for (page in PlayerPage.entries) {
                    Tab(
                        selected = pagerState.currentPage == page.ordinal,
                        onClick = { scope.launch { pagerState.animateScrollToPage(page.ordinal) } },
                    ) {
                        Text(
                            stringResource(page.label),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                    }
                }
            }
            HorizontalPager(
                state = pagerState,
                // A selection drag and the lookup sheet own horizontal movement while they last.
                userScrollEnabled = state.selection == null && state.lookup == null,
                beyondViewportPageCount = 1,
                key = { PlayerPage.entries[it].name },
                modifier = Modifier.weight(1f),
            ) { index ->
                when (PlayerPage.entries[index]) {
                    PlayerPage.Details -> state.episode?.let { episode ->
                        EpisodeDetails(
                            episode = episode,
                            podcastTitle = pages.podcastTitle,
                            chapters = pages.chapters,
                            onChapter = vm::seek,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    PlayerPage.Transcript -> Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                        // Selectable so errors can be long-pressed and copied.
                        val micPermission = rememberLauncherForActivityResult(
                            ActivityResultContracts.RequestPermission(),
                        ) { vm.onMicPermissionResult(it) }
                        SelectionContainer {
                            StatusLine(
                                state,
                                onRequestPermission = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
                                onRetry = vm::retryTranscription,
                            )
                        }
                        state.engineNote?.let { note ->
                            EngineNoteRow(
                                note,
                                onUseSmaller = { vm.chooseParakeetModel(AsrModels.PARAKEET_SMALL) },
                                onDismiss = vm::dismissEngineNote,
                            )
                        }
                        if (debug) DebugPanel()
                        Transcript(
                            segments = state.segments,
                            view = transcriptView,
                            loopSegment = state.loopSegment,
                            selection = state.selection,
                            opening = state.episode?.id?.let { "$it#${state.placement}" },
                            onWordTap = vm::onWordTap,
                            onGapTap = if (state.textOnly) { _ -> } else vm::playFrom,
                            onWordLongPress = vm::startSelection,
                            onSelectionDrag = vm::dragSelection,
                            onSelectionEnd = vm::explainSelection,
                            translations = state.translation?.texts.orEmpty(),
                            onRenameSpeaker = vm::renameSpeaker,
                            unspaced = Words.unspaced(state.language),
                            autoSpeakers = state.autoSpeakers,
                            onRejectSpeaker = vm::rejectSpeakerName,
                            adsBefore = state.adsBefore,
                            showTimes = !state.textOnly,
                        )
                    }

                    PlayerPage.UpNext -> UpNext(pages.upNext, pages.queue, pages.transcribingAhead)
                }
            }
        }
    }

    state.lookup?.let { stack ->
        val ask = askGemini?.let { rememberAskGemini(it, vm::pause, vm::handOffLookup) }
        LookupSheet(
            stack,
            LookupSheetActions(
                onLanguage = vm::setLookupLanguage,
                onBack = vm::lookupBack,
                onBackTo = vm::lookupBackTo,
                onWordLongPress = vm::startAnswerSelection,
                onWordDrag = vm::dragAnswerSelection,
                onLookUpSelection = vm::lookUpAnswerSelection,
                onClearSelection = vm::clearAnswerSelection,
                onPlayHere = vm::playAsSaidHere,
                onSpeak = vm::speakStandard,
                onAcceptOffer = vm::acceptDictionaryOffer,
                onDismissOffer = vm::dismissDictionaryOffer,
                onAcceptLlmOffer = vm::acceptLlmOffer,
                onDismissLlmOffer = vm::dismissLlmOffer,
                onDismiss = vm::dismissLookup,
                onDownloadPack = vm::downloadPack,
                onOpenSettings = onShowSettings,
                onDictionaryChip = vm::chooseDictionaryChip,
            ),
            offer = state.dictionaryOffer,
            note = state.lookupNote,
            findingHere = state.findingHere,
            llmOffer = state.llmOffer,
            llmState = state.llmOffer?.let { llmStates[it.model.id] },
            packStates = packStates,
            askGemini = ask,
            secondLanguage = if (ask != null) rememberSecondLanguage(state.language) else { _ -> null },
        )
    }
}

/** Latest debug log lines, shown live when debug mode is on. */
@Composable
private fun DebugPanel() {
    val lines by DebugLog.lines.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
    ) {
        Column(Modifier.padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.player_debug),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    copyToClipboard(context, DebugLog.deviceInfo(context) + "\n" + DebugLog.text())
                }) {
                    Text(stringResource(R.string.player_copy_log))
                }
            }
            SelectionContainer {
                Text(
                    lines.takeLast(6).joinToString("\n"),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    maxLines = 12,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** How the publisher transcript lines up with this download's audio (#56). */
@Composable
internal fun SyncNote(sync: SyncState?, onRequestPermission: () -> Unit) {
    val style = MaterialTheme.typography.labelSmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (sync) {
        null -> Unit

        SyncState.Syncing -> Text(stringResource(R.string.player_syncing), style = style, color = muted)

        SyncState.NeedsPermission -> {
            Text(
                stringResource(R.string.player_sync_permission),
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onRequestPermission, modifier = Modifier.padding(top = 6.dp)) {
                Text(stringResource(R.string.player_allow))
            }
        }

        is SyncState.Synced -> if (sync.ads > 0) {
            Text(
                pluralStringResource(R.plurals.player_synced_ads, sync.ads, sync.ads),
                style = style,
                color = muted,
            )
        }

        is SyncState.Failed -> Text(sync.message.asString(), style = style, color = MaterialTheme.colorScheme.error)

        SyncState.PublisherTimings -> Text(
            stringResource(R.string.player_sync_publisher_timings),
            style = style,
            color = muted,
        )

        SyncState.TextOnly -> Text(stringResource(R.string.player_text_only), style = style, color = muted)
    }
}

@Composable
internal fun StatusLine(state: PlayerState, onRequestPermission: () -> Unit, onRetry: () -> Unit) {
    val style = MaterialTheme.typography.bodySmall
    Column(Modifier.padding(vertical = 6.dp)) {
        state.playbackError?.let {
            Text(it.asString(), color = MaterialTheme.colorScheme.error, style = style)
        }
        state.translation?.let { translation ->
            val name = PlayerText.languageName(translation.language)
            val withWords = state.segments.count { it.words.isNotEmpty() }
            when (val status = translation.status) {
                TranslationStatus.Downloading -> Text(
                    stringResource(R.string.player_translation_downloading, name),
                    style = style,
                )

                TranslationStatus.Translating -> Text(
                    pluralStringResource(
                        R.plurals.player_translating,
                        withWords,
                        name,
                        translation.texts.size,
                        withWords,
                    ),
                    style = style,
                )

                TranslationStatus.Done -> Unit

                is TranslationStatus.Failed -> Text(
                    status.message.asString(),
                    color = MaterialTheme.colorScheme.error,
                    style = style,
                )
            }
        }
        if (LanguageFeatures.limited(state.language)) {
            Text(
                stringResource(
                    if (LanguageFeatures.nameCorrection(state.language)) {
                        R.string.player_language_note_parakeet
                    } else {
                        R.string.player_language_note
                    },
                    PlayerText.languageName(state.language),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.publisherNote?.let {
            Text(
                it.asString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when (val status = state.status) {
            TranscriptStatus.Idle -> Unit

            TranscriptStatus.Done -> {
                state.transcriptLabel?.let {
                    Text(
                        stringResource(R.string.player_transcript_label, transcriptLabel(it)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SyncNote(state.sync, onRequestPermission)
            }

            TranscriptStatus.Preparing -> Text(stringResource(R.string.player_preparing), style = style)

            TranscriptStatus.NeedsPermission -> {
                Text(
                    stringResource(R.string.player_transcribe_permission),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = onRequestPermission, modifier = Modifier.padding(top = 6.dp)) {
                    Text(stringResource(R.string.player_allow_and_transcribe))
                }
            }

            TranscriptStatus.LoadingPublisherTranscript -> {
                Text(stringResource(R.string.player_loading_publisher), style = style)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            }

            TranscriptStatus.DownloadingModel -> {
                Text(stringResource(R.string.player_downloading_speech_model), style = style)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            }

            is TranscriptStatus.Transcribing -> {
                val total = if (status.totalMs > 0) " / ${Formats.clock(status.totalMs)}" else ""
                val separator = stringResource(R.string.common_separator)
                val engine = if (status.engine.isNotEmpty()) separator + status.engine else ""
                Text(
                    stringResource(R.string.player_transcribing, Formats.clock(status.processedMs) + total) + engine,
                    style = style,
                )
                val st = status.stats
                if (st.phrases > 0) {
                    Text(
                        listOf(
                            pluralStringResource(R.plurals.player_stats_phrases, st.phrases, st.phrases),
                            pluralStringResource(R.plurals.player_stats_empty, st.empty, st.empty),
                            pluralStringResource(R.plurals.player_stats_errors, st.errors, st.errors),
                        ).joinToString(separator),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                st.lastError?.let {
                    Text(
                        stringResource(R.string.player_last_error, it),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (status.totalMs > 0) {
                    LinearProgressIndicator(
                        progress = { (status.processedMs.toFloat() / status.totalMs).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }

            is TranscriptStatus.Failed -> {
                Text(
                    stringResource(R.string.player_transcription_failed, status.message.asString()),
                    color = MaterialTheme.colorScheme.error,
                    style = style,
                )
                OutlinedButton(onClick = onRetry, modifier = Modifier.padding(top = 4.dp)) {
                    Text(stringResource(R.string.player_retry))
                }
            }
        }
        if (state.segments.isEmpty() && state.status !is TranscriptStatus.Failed) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.player_transcript_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The transcript list: phrases as [view] marks them, opening at its position once per [opening]:
 * per episode, and again when it moves to where another device left off.
 */
@Composable
internal fun Transcript(
    segments: List<TranscriptSegment>,
    view: TranscriptView,
    loopSegment: Int?,
    selection: IntRange?,
    opening: String?,
    onWordTap: (TranscriptWord) -> Unit,
    onGapTap: (Long) -> Unit,
    onWordLongPress: (TranscriptWord) -> Unit,
    onSelectionDrag: (Int) -> Unit,
    onSelectionEnd: () -> Unit,
    translations: Map<Int, String>,
    onRenameSpeaker: (from: String, to: String) -> Unit,
    unspaced: Boolean,
    autoSpeakers: Set<String>,
    onRejectSpeaker: (String) -> Unit,
    adsBefore: Map<Int, AdSpan>,
    showTimes: Boolean = true,
) {
    val listState = rememberLazyListState()
    val layout = remember { WordLayout() }
    var renaming by remember { mutableStateOf<String?>(null) }
    renaming?.let { speaker ->
        RenameSpeakerDialog(
            speaker = speaker,
            automatic = speaker in autoSpeakers,
            onRename = { name ->
                renaming = null
                onRenameSpeaker(speaker, name)
            },
            onReject = {
                renaming = null
                onRejectSpeaker(speaker)
            },
            onDismiss = { renaming = null },
        )
    }

    OpenAtSavedPosition(listState, opening, view.openAt)

    val active by rememberUpdatedState(view.activeSegment to view.activeWord)
    LaunchedEffect(view.follow) {
        if (!view.follow) return@LaunchedEffect
        var shownSegment = -1
        snapshotFlow { active }.conflate().collect { (segment, word) ->
            if (segment < 0 || listState.isScrollInProgress) return@collect
            if (segment != shownSegment) {
                shownSegment = segment
                if (bringInPhrase(listState, segment)) return@collect
            }
            followWord(listState, layout, word)
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                layout.origin = it.positionInWindow()
                layout.height = it.size.height.toFloat()
            }
            .pointerInput(layout) { selectionDrag(layout, onSelectionDrag, onSelectionEnd) },
    ) {
        itemsIndexed(segments, key = { _, segment -> segment.index }) { i, segment ->
            SegmentRow(
                segment = segment,
                speaker = segment.speaker.takeIf { startsSpeakerTurn(segments, i) },
                onSpeakerTap = { renaming = it },
                activeWordIndex = if (segment.index == view.activeSegment) view.activeWord else -1,
                isActive = segment.index == view.activeSegment,
                isHeard = isHeard(segment.index, view.firstUnheard),
                isLooping = segment.index == loopSegment,
                selection = selection?.takeIf {
                    segment.words.isNotEmpty() && it.last >= segment.words.first().index &&
                        it.first <= segment.words.last().index
                },
                onWordTap = onWordTap,
                onGapTap = onGapTap,
                onWordLongPress = { word ->
                    layout.dragging = true
                    onWordLongPress(word)
                },
                layout = layout,
                translation = translations[segment.index],
                adBefore = adsBefore[segment.index],
                unspaced = unspaced,
                showTime = showTimes,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SegmentRow(
    segment: TranscriptSegment,
    speaker: String?,
    onSpeakerTap: (String) -> Unit,
    activeWordIndex: Int,
    isActive: Boolean,
    isHeard: Boolean,
    isLooping: Boolean,
    selection: IntRange?,
    onWordTap: (TranscriptWord) -> Unit,
    onGapTap: (Long) -> Unit,
    onWordLongPress: (TranscriptWord) -> Unit,
    layout: WordLayout,
    translation: String?,
    adBefore: AdSpan?,
    unspaced: Boolean = false,
    showTime: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (isActive || isLooping) colors.surfaceVariant else Color.Transparent)
            .alpha(if (isHeard && !isActive && !isLooping) HEARD_ALPHA else 1f)
            .semantics { heard = isHeard && !isActive && !isLooping }
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        adBefore?.let { ad ->
            val skipAd = stringResource(R.string.player_skip_ad)
            Text(
                stringResource(
                    R.string.player_ad,
                    Formats.clock(ad.startMs.coerceAtLeast(0)),
                    Formats.clock(ad.endMs - ad.startMs),
                ),
                style = MaterialTheme.typography.labelMedium,
                fontStyle = FontStyle.Italic,
                color = colors.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.surfaceVariant)
                    .clickable(onClickLabel = skipAd) { onGapTap(ad.endMs) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        speaker?.let { name ->
            val rename = stringResource(R.string.player_rename_speaker)
            Text(
                name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = colors.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClickLabel = rename) { onSpeakerTap(name) }
                    .padding(top = 6.dp, bottom = 2.dp),
            )
        }
        if (showTime) {
            Text(
                if (isLooping) {
                    stringResource(R.string.player_looping, Formats.clock(segment.startMs))
                } else {
                    Formats.clock(segment.startMs)
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (isLooping) colors.primary else colors.onSurfaceVariant,
            )
        }
        if (segment.words.isEmpty()) {
            Text(
                stringResource(R.string.player_no_speech, Formats.clock(segment.endMs - segment.startMs)),
                style = MaterialTheme.typography.bodyMedium,
                fontStyle = FontStyle.Italic,
                color = colors.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onGapTap(segment.startMs) }
                    .padding(vertical = 2.dp),
            )
            return@Column
        }
        // Words are laid out as boxes, so lines break only between words. Japanese has no spaces
        // and its punctuation is part of the word before it (JapaneseWords), which keeps 、。 off the
        // start of a line without a line breaker.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(if (unspaced) 0.dp else 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (word in segment.words) {
                val isWordActive = word.index == activeWordIndex
                val isSelected = selection != null && word.index in selection
                val background = when {
                    isSelected -> colors.tertiaryContainer
                    isWordActive -> colors.primaryContainer
                    else -> Color.Transparent
                }
                val foreground = when {
                    isSelected -> colors.onTertiaryContainer
                    isWordActive -> colors.onPrimaryContainer
                    else -> colors.onSurface
                }
                TranscriptWordText(
                    text = word.text,
                    isActive = isWordActive,
                    background = background,
                    foreground = foreground,
                    onClick = { onWordTap(word) },
                    onLongClick = { onWordLongPress(word) },
                    horizontalPadding = if (unspaced) 1.dp else 3.dp,
                    modifier = Modifier.onGloballyPositioned { layout.place(word.index, it.boundsInWindow()) },
                )
                DisposableEffect(word.index) { onDispose { layout.remove(word.index) } }
            }
        }
        translation?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isActive) colors.onSurface else colors.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onGapTap(segment.startMs) }
                    .padding(vertical = 2.dp),
            )
        }
    }
}

/**
 * Shows the phrase at the saved position ([openAt], from `phraseToShow`) once per [opening],
 * without playing and without animating, the previous phrase at the top as while
 * playing. The phrases may come after the list (a transcript loading or still being made), so it
 * waits for them; at the first phrase the list is already where it should be.
 */
@Composable
private fun OpenAtSavedPosition(listState: LazyListState, opening: String?, openAt: Int) {
    var placed by remember(opening) { mutableStateOf(false) }
    LaunchedEffect(opening, openAt) {
        if (placed || openAt < 0) return@LaunchedEffect
        placed = true
        if (openAt > 0) listState.scrollToItem(openAt - 1)
    }
}

/**
 * A new phrase is brought in as before (the previous phrase at the top) when it fits on screen
 * whole and isn't comfortably visible already; true when it scrolled for it.
 */
private suspend fun bringInPhrase(listState: LazyListState, segment: Int): Boolean {
    val info = listState.layoutInfo
    val visible = info.visibleItemsInfo
    if (visible.drop(1).dropLast(1).any { it.index == segment }) return false
    val item = visible.firstOrNull { it.index == segment }
    val viewport = info.viewportEndOffset - info.viewportStartOffset
    if (item != null && item.size > viewport) return false
    listState.animateScrollToItem((segment - 1).coerceAtLeast(0))
    return true
}

/**
 * Keeps the active word's line in view ([TranscriptFollow]): the list's own bounds are the
 * viewport, as the player controls sit below it, not over it. A word not laid out (its phrase
 * off screen) waits for the next phrase to be brought in, as before.
 */
private suspend fun followWord(listState: LazyListState, layout: WordLayout, word: Int) {
    if (word < 0) return
    val box = layout.box(word) ?: return
    val by = TranscriptFollow.scrollBy(
        box.top,
        box.bottom,
        layout.origin.y,
        layout.origin.y + layout.height,
        box.bottom - box.top,
    ) ?: return
    listState.animateScrollBy(by)
}

/** Where each visible word is on screen (window coordinates), for selecting by dragging. */
private class WordLayout {
    var origin = Offset.Zero
    var height = 0f
    var dragging = false
    private val boxes = HashMap<Int, WordBox>()

    fun place(index: Int, bounds: Rect) {
        boxes[index] = WordBox(index, bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    fun remove(index: Int) {
        boxes.remove(index)
    }

    fun box(index: Int): WordBox? = boxes[index]

    fun wordAt(local: Offset): Int? = wordAt(boxes.values, local.x + origin.x, local.y + origin.y)
}

/**
 * After a long-press started a selection (see [WordLayout.dragging]), follows the same finger (or
 * the held mouse button) and extends the selection to the word under it, up to
 * [WordSelection.MAX_WORDS]; lifting it looks the selection up ([onEnd]). Events are taken in the
 * Initial pass, before the words and the list see them, so the drag neither scrolls the list nor
 * seeks on release.
 */
private suspend fun PointerInputScope.selectionDrag(layout: WordLayout, onDrag: (Int) -> Unit, onEnd: () -> Unit) {
    awaitEachGesture {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (layout.dragging) {
                for (change in event.changes) {
                    layout.wordAt(change.position)?.let(onDrag)
                    change.consume()
                }
            }
            if (event.changes.none { it.pressed }) {
                if (layout.dragging) onEnd()
                layout.dragging = false
                break
            }
        }
    }
}

@Composable
private fun TranslationDialog(
    current: LookupLanguage?,
    spoken: String,
    onChoose: (LookupLanguage?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.player_translate_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.player_translate_text),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                val choices = listOf<LookupLanguage?>(null) + LookupLanguage.ALL.filter { it.code != spoken }
                for (language in choices) {
                    Row(
                        Modifier.fillMaxWidth().clickable { onChoose(language) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = language == current, onClick = { onChoose(language) })
                        Text(
                            language?.displayName ?: stringResource(R.string.common_off),
                            Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } },
    )
}

@Composable
private fun RenameSpeakerDialog(
    speaker: String,
    automatic: Boolean,
    onRename: (String) -> Unit,
    onReject: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(speaker) { mutableStateOf(speaker) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.player_rename_speaker)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.player_speaker_name)) },
                )
                Text(
                    stringResource(R.string.player_rename_text),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (automatic) {
                    TextButton(onClick = onReject) { Text(stringResource(R.string.player_not_speaker, speaker)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onRename(name)
            }, enabled = name.isNotBlank()) { Text(stringResource(R.string.player_rename)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/**
 * One transcript word. It always takes the width of its bold version, so bolding the active word
 * never pushes it onto the next line and reflows the paragraph as the highlight moves. The active
 * word is read as "Now playing: <word>", so TalkBack users (and the Maestro flows) can tell it
 * apart without the colour. A state description would be the usual way, but neither UI Automator
 * dumps nor Maestro expose it, so the flows couldn't check it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TranscriptWordText(
    text: String,
    isActive: Boolean,
    background: Color,
    foreground: Color,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 3.dp,
) {
    val nowPlaying = stringResource(R.string.player_word_now_playing, text)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { if (isActive) contentDescription = nowPlaying }
            .padding(horizontal = horizontalPadding, vertical = 1.dp),
    ) {
        Text(
            text = text,
            fontSize = WORD_FONT_SIZE,
            fontWeight = FontWeight.Bold,
            color = Color.Transparent,
            modifier = Modifier.clearAndSetSemantics {},
        )
        Text(
            text = text,
            fontSize = WORD_FONT_SIZE,
            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
            color = foreground,
        )
    }
}

/** What the transport bar asks of its owner. */
internal class TransportActions(
    val seek: (Long) -> Unit,
    val toggleLoop: () -> Unit,
    val previousPhrase: () -> Unit,
    val rewind: () -> Unit,
    val togglePlay: () -> Unit,
    val nextPhrase: () -> Unit,
    val setSpeed: (Float) -> Unit,
)

/**
 * The position slider, which seeks once when let go, and the playback buttons. In a [repeatGap]
 * (Pause to repeat's pause, which ends by itself) the play button is described as such, so TalkBack
 * users (and the Maestro flows) can tell it from a pause that waits for them.
 */
@Composable
internal fun Transport(state: PlayerState, actions: TransportActions, repeatGap: Boolean = false) {
    val duration = state.durationMs.takeIf { it > 0 } ?: state.episode?.durationMs ?: 0L
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shownPosition = dragging?.let { (it * duration).toLong() } ?: state.positionMs
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Formats.clock(shownPosition), style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = if (duration > 0) (shownPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        dragging?.let { actions.seek((it * duration).toLong()) }
                        dragging = null
                    },
                    enabled = duration > 0,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(
                    if (duration >
                        0
                    ) {
                        Formats.clock(duration)
                    } else {
                        "--:--"
                    },
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconToggleButton(checked = state.loopSegment != null, onCheckedChange = { actions.toggleLoop() }) {
                    Icon(
                        painterResource(R.drawable.ic_loop),
                        contentDescription = stringResource(
                            if (state.loopSegment !=
                                null
                            ) {
                                R.string.player_stop_looping
                            } else {
                                R.string.player_loop_phrase
                            },
                        ),
                        tint = if (state.loopSegment !=
                            null
                        ) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            LocalContentColor.current
                        },
                    )
                }
                IconButton(onClick = actions.previousPhrase) {
                    Icon(
                        painterResource(R.drawable.ic_previous_phrase),
                        contentDescription = stringResource(R.string.player_previous_phrase),
                    )
                }
                IconButton(onClick = actions.rewind) {
                    Icon(
                        painterResource(R.drawable.ic_rewind),
                        contentDescription = stringResource(R.string.player_back_3_seconds),
                    )
                }
                FilledIconButton(onClick = actions.togglePlay, modifier = Modifier.size(56.dp)) {
                    Icon(
                        painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                        contentDescription = stringResource(
                            when {
                                state.isPlaying -> R.string.common_pause
                                repeatGap -> R.string.player_play_in_repeat_gap
                                else -> R.string.common_play
                            },
                        ),
                        modifier = Modifier.size(32.dp),
                    )
                }
                IconButton(onClick = actions.nextPhrase) {
                    Icon(
                        painterResource(R.drawable.ic_next_phrase),
                        contentDescription = stringResource(R.string.player_next_phrase),
                    )
                }
                val speedDescription = stringResource(R.string.player_speed_description, state.speed.toString())
                TextButton(
                    onClick = { actions.setSpeed(PlaybackSpeeds.next(state.speed)) },
                    modifier = Modifier.semantics { contentDescription = speedDescription },
                ) { Text(stringResource(R.string.player_speed, state.speed.toString())) }
            }
        }
    }
}
