package io.github.igarashitm.shadowcast.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.language.LanguageFeatures
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.language.Words
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.TextApp
import io.github.igarashitm.shadowcast.lookup.TextApps
import io.github.igarashitm.shadowcast.transcript.AdSpan
import io.github.igarashitm.shadowcast.transcript.PublisherTranscript
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptSource
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import io.github.igarashitm.shadowcast.transcript.WordBox
import io.github.igarashitm.shadowcast.transcript.WordSelection
import io.github.igarashitm.shadowcast.transcript.activeSegmentIndex
import io.github.igarashitm.shadowcast.transcript.activeWordIndex
import io.github.igarashitm.shadowcast.transcript.startsSpeakerTurn
import io.github.igarashitm.shadowcast.transcript.wordAt

private const val REWIND_MS = 3_000L
private val SPEEDS = listOf(0.75f, 0.85f, 1.0f)
private val WORD_FONT_SIZE = 20.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(state: PlayerState, vm: ShadowcastViewModel, onShowQueue: () -> Unit, onShowDebug: () -> Unit) {
    val debug by DebugLog.enabled.collectAsStateWithLifecycle()
    // The phrase under the playhead, if any (positions between phrases, e.g. music, have none).
    val activeSegment = activeSegmentIndex(state.segments, state.positionMs)
        .takeIf { it >= 0 && state.positionMs < state.segments[it].endMs } ?: -1
    val activeIndex = activeWordIndex(state.words, state.positionMs)
        .takeIf { it >= 0 && state.words[it].segmentIndex == activeSegment } ?: -1
    var menuOpen by remember { mutableStateOf(false) }
    var choosingTranslation by remember { mutableStateOf(false) }
    var choosingLanguage by remember { mutableStateOf(false) }
    if (choosingLanguage) {
        LanguageDialog(
            current = state.episode?.languageOverride,
            defaultLabel = "Study language",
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
                navigationIcon = { TextButton(onClick = vm::minimizePlayer) { Text("‹ Library") } },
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
                            text = { Text("Up Next") },
                            onClick = {
                                menuOpen = false
                                onShowQueue()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                val current = state.translation?.language?.displayName
                                Text(if (current != null) "Translate: $current…" else "Translate…")
                            },
                            onClick = {
                                menuOpen = false
                                choosingTranslation = true
                            },
                        )
                        if (state.isFile) {
                            DropdownMenuItem(
                                text = { Text("Language: ${Languages.nativeName(state.language)}…") },
                                onClick = {
                                    menuOpen = false
                                    choosingLanguage = true
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Stop and close") },
                            onClick = {
                                menuOpen = false
                                vm.closePlayer()
                            },
                        )
                        if (TranscriptSource.PUBLISHER in state.sources) {
                            val showing = state.source
                            val other = if (showing == TranscriptSource.PUBLISHER) {
                                TranscriptSource.DEVICE
                            } else {
                                TranscriptSource.PUBLISHER
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        when {
                                            other == TranscriptSource.PUBLISHER -> "Show the publisher's transcript"
                                            (state.episode?.transcribedMs ?: 0) > 0 -> "Show the on-device transcript"
                                            else -> "Transcribe on device instead"
                                        },
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    vm.setTranscriptSource(other)
                                },
                            )
                        }
                        if (state.source == TranscriptSource.DEVICE) {
                            DropdownMenuItem(
                                text = { Text("Re-transcribe on device") },
                                onClick = {
                                    menuOpen = false
                                    vm.retranscribe()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Debug log") },
                            onClick = {
                                menuOpen = false
                                onShowDebug()
                            },
                        )
                    }
                },
            )
        },
        bottomBar = {
            Column {
                state.selection?.let { range ->
                    SelectionBar(
                        text = state.words.subList(range.first, range.last + 1)
                            .joinToString(Words.separator(state.language)) { it.text },
                        onExplain = vm::explainSelection,
                        onCancel = vm::clearSelection,
                    )
                }
                Transport(state, vm)
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            // Selectable so errors can be long-pressed and copied.
            val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                vm.onMicPermissionResult(it)
            }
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
                activeWordIndex = activeIndex,
                activeSegment = activeSegment,
                loopSegment = state.loopSegment,
                selection = state.selection,
                autoScroll = state.isPlaying && state.selection == null,
                onWordTap = vm::onWordTap,
                onGapTap = vm::playFrom,
                onWordLongPress = vm::startSelection,
                onSelectionDrag = vm::dragSelection,
                translations = state.translation?.texts.orEmpty(),
                onRenameSpeaker = vm::renameSpeaker,
                unspaced = Words.unspaced(state.language),
                autoSpeakers = state.autoSpeakers,
                onRejectSpeaker = vm::rejectSpeakerName,
                adsBefore = state.adsBefore,
            )
        }
    }

    val context = LocalContext.current
    state.lookup?.let { stack ->
        LookupSheet(
            stack,
            state.textApps,
            LookupSheetActions(
                onLanguage = vm::setLookupLanguage,
                onBack = vm::lookupBack,
                onBackTo = vm::lookupBackTo,
                onWordLongPress = vm::startAnswerSelection,
                onWordDrag = vm::dragAnswerSelection,
                onWordTap = vm::tapAnswerWord,
                onLookUpSelection = vm::lookUpAnswerSelection,
                onClearSelection = vm::clearAnswerSelection,
                onOpenWith = { app -> openWith(context, app, stack.top.request.expression) },
                onDismiss = vm::dismissLookup,
            ),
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
                Text("Debug", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    copyToClipboard(context, DebugLog.deviceInfo(context) + "\n" + DebugLog.text())
                }) {
                    Text("Copy log")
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
private fun SyncNote(sync: SyncState?, onRequestPermission: () -> Unit) {
    val style = MaterialTheme.typography.labelSmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (sync) {
        null -> Unit

        SyncState.Syncing -> Text("Syncing with audio…", style = style, color = muted)

        SyncState.NeedsPermission -> {
            Text(
                "To sync this transcript with the audio, Android's speech recognizer needs the microphone " +
                    "permission, even for audio files. Shadowcast only reads the file; it never records you.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onRequestPermission, modifier = Modifier.padding(top = 6.dp)) { Text("Allow") }
        }

        is SyncState.Synced -> if (sync.ads > 0) {
            Text(
                "Synced with the audio; ${sync.ads} inserted ${if (sync.ads == 1) "ad" else "ads"} marked",
                style = style,
                color = muted,
            )
        }

        is SyncState.Failed -> Text(sync.message, style = style, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun StatusLine(state: PlayerState, onRequestPermission: () -> Unit, onRetry: () -> Unit) {
    val style = MaterialTheme.typography.bodySmall
    Column(Modifier.padding(vertical = 6.dp)) {
        state.playbackError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = style)
        }
        state.translation?.let { translation ->
            val name = translation.language.englishName
            val withWords = state.segments.count { it.words.isNotEmpty() }
            when (val status = translation.status) {
                TranslationStatus.Downloading -> Text("Downloading the $name translation model…", style = style)

                TranslationStatus.Translating -> Text(
                    "Translating into $name… ${translation.texts.size} / $withWords phrases",
                    style = style,
                )

                TranslationStatus.Done -> Unit

                is TranslationStatus.Failed -> Text(
                    status.message,
                    color = MaterialTheme.colorScheme.error,
                    style = style,
                )
            }
        }
        LanguageFeatures.playerNote(state.language)?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.publisherNote?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when (val status = state.status) {
            TranscriptStatus.Idle -> Unit

            TranscriptStatus.Done -> {
                state.transcriptLabel?.let {
                    Text(
                        "Transcript: $it",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SyncNote(state.sync, onRequestPermission)
            }

            TranscriptStatus.Preparing -> Text("Preparing transcription…", style = style)

            TranscriptStatus.NeedsPermission -> {
                Text(
                    "To transcribe, Android's speech recognizer needs the microphone permission, " +
                        "even for audio files. Shadowcast only reads the file; it never records you.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = onRequestPermission, modifier = Modifier.padding(top = 6.dp)) {
                    Text("Allow and transcribe")
                }
            }

            TranscriptStatus.LoadingPublisherTranscript -> {
                Text("Loading the publisher's transcript…", style = style)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            }

            TranscriptStatus.DownloadingModel -> {
                Text("Downloading speech model (first time only)…", style = style)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            }

            is TranscriptStatus.Transcribing -> {
                val total = if (status.totalMs > 0) " / ${formatTime(status.totalMs)}" else ""
                val engine = if (status.engine.isNotEmpty()) " · ${status.engine}" else ""
                Text("Transcribing… ${formatTime(status.processedMs)}$total$engine", style = style)
                val st = status.stats
                if (st.phrases > 0) {
                    Text(
                        "${st.phrases} phrases · ${st.empty} empty · ${st.errors} errors",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                st.lastError?.let {
                    Text(
                        "Last error: $it",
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
                    "Transcription failed: ${status.message}",
                    color = MaterialTheme.colorScheme.error,
                    style = style,
                )
                OutlinedButton(onClick = onRetry, modifier = Modifier.padding(top = 4.dp)) { Text("Retry") }
            }
        }
        if (state.segments.isEmpty() && state.status !is TranscriptStatus.Failed) {
            Spacer(Modifier.height(8.dp))
            Text(
                "The transcript appears here as it's generated. Tap a word to jump there; long-press to look it up.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Transcript(
    segments: List<TranscriptSegment>,
    activeWordIndex: Int,
    activeSegment: Int,
    loopSegment: Int?,
    selection: IntRange?,
    autoScroll: Boolean,
    onWordTap: (TranscriptWord) -> Unit,
    onGapTap: (Long) -> Unit,
    onWordLongPress: (TranscriptWord) -> Unit,
    onSelectionDrag: (Int) -> Unit,
    translations: Map<Int, String>,
    onRenameSpeaker: (from: String, to: String) -> Unit,
    unspaced: Boolean,
    autoSpeakers: Set<String>,
    onRejectSpeaker: (String) -> Unit,
    adsBefore: Map<Int, AdSpan>,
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

    // Keep the phrase being spoken on screen, unless the user is scrolling around.
    LaunchedEffect(activeSegment, autoScroll) {
        if (!autoScroll || activeSegment < 0 || listState.isScrollInProgress) return@LaunchedEffect
        val visible = listState.layoutInfo.visibleItemsInfo
        val comfortablyVisible = visible.drop(1).dropLast(1).any { it.index == activeSegment }
        if (!comfortablyVisible) listState.animateScrollToItem((activeSegment - 1).coerceAtLeast(0))
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { layout.origin = it.positionInWindow() }
            .pointerInput(layout) { selectionDrag(layout, onSelectionDrag) },
    ) {
        itemsIndexed(segments, key = { _, segment -> segment.index }) { i, segment ->
            SegmentRow(
                segment = segment,
                speaker = segment.speaker.takeIf { startsSpeakerTurn(segments, i) },
                onSpeakerTap = { renaming = it },
                activeWordIndex = if (segment.index == activeSegment) activeWordIndex else -1,
                isActive = segment.index == activeSegment,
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
    isLooping: Boolean,
    selection: IntRange?,
    onWordTap: (TranscriptWord) -> Unit,
    onGapTap: (Long) -> Unit,
    onWordLongPress: (TranscriptWord) -> Unit,
    layout: WordLayout,
    translation: String?,
    adBefore: AdSpan?,
    unspaced: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (isActive || isLooping) colors.surfaceVariant else Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        adBefore?.let { ad ->
            Text(
                "Ad · ${formatTime(ad.endMs - ad.startMs)} · tap to skip",
                style = MaterialTheme.typography.labelMedium,
                fontStyle = FontStyle.Italic,
                color = colors.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.surfaceVariant)
                    .clickable(onClickLabel = "Skip the ad") { onGapTap(ad.endMs) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        speaker?.let { name ->
            Text(
                name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = colors.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClickLabel = "Rename speaker") { onSpeakerTap(name) }
                    .padding(top = 6.dp, bottom = 2.dp),
            )
        }
        Text(
            formatTime(segment.startMs) + if (isLooping) "  ↻ looping" else "",
            style = MaterialTheme.typography.labelSmall,
            color = if (isLooping) colors.primary else colors.onSurfaceVariant,
        )
        if (segment.words.isEmpty()) {
            Text(
                "♪ No speech recognized here (${formatTime(segment.endMs - segment.startMs)})",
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

/** Where each visible word is on screen (window coordinates), for selecting by dragging. */
private class WordLayout {
    var origin = Offset.Zero
    var dragging = false
    private val boxes = HashMap<Int, WordBox>()

    fun place(index: Int, bounds: Rect) {
        boxes[index] = WordBox(index, bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    fun remove(index: Int) {
        boxes.remove(index)
    }

    fun wordAt(local: Offset): Int? = wordAt(boxes.values, local.x + origin.x, local.y + origin.y)
}

/**
 * After a long-press started a selection (see [WordLayout.dragging]), follows the same finger and
 * extends the selection to the word under it. Events are taken in the Initial pass, before the
 * words and the list see them, so the drag neither scrolls the list nor seeks on release.
 */
private suspend fun PointerInputScope.selectionDrag(layout: WordLayout, onDrag: (Int) -> Unit) {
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
        title = { Text("Translate the transcript") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Each phrase gets its translation underneath, made on your device. The first use of a language " +
                        "downloads its model (about 30 MB).",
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
                        Text(language?.displayName ?: "Off", Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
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
        title = { Text("Rename speaker") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Name") },
                )
                Text(
                    "The name stays with this voice: later phrases and the podcast's next episodes get it too.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (automatic) {
                    TextButton(onClick = onReject) { Text("Not $speaker") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onRename(name) }, enabled = name.isNotBlank()) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * One transcript word. It always takes the width of its bold version, so bolding the active word
 * never pushes it onto the next line and reflows the paragraph as the highlight moves.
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
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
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

@Composable
private fun SelectionBar(text: String, onExplain: () -> Unit, onCancel: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                "Drag to select up to ${WordSelection.MAX_WORDS} words, or tap a word to move the nearer end",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "“$text”",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCancel) { Text("Cancel") }
                Button(onClick = onExplain) { Text("Explain") }
            }
        }
    }
}

@Composable
private fun Transport(state: PlayerState, vm: ShadowcastViewModel) {
    val duration = state.durationMs.takeIf { it > 0 } ?: state.episode?.durationMs ?: 0L
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shownPosition = dragging?.let { (it * duration).toLong() } ?: state.positionMs
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatTime(shownPosition), style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = if (duration > 0) (shownPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        dragging?.let { vm.seek((it * duration).toLong()) }
                        dragging = null
                    },
                    enabled = duration > 0,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(if (duration > 0) formatTime(duration) else "--:--", style = MaterialTheme.typography.labelMedium)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconToggleButton(checked = state.loopSegment != null, onCheckedChange = { vm.toggleLoop() }) {
                    Icon(
                        painterResource(R.drawable.ic_loop),
                        contentDescription = if (state.loopSegment !=
                            null
                        ) {
                            "Stop looping the phrase"
                        } else {
                            "Loop the phrase"
                        },
                        tint = if (state.loopSegment !=
                            null
                        ) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            LocalContentColor.current
                        },
                    )
                }
                IconButton(onClick = vm::previousPhrase) {
                    Icon(painterResource(R.drawable.ic_previous_phrase), contentDescription = "Previous phrase")
                }
                IconButton(onClick = { vm.rewind(REWIND_MS) }) {
                    Icon(painterResource(R.drawable.ic_rewind), contentDescription = "Back 3 seconds")
                }
                FilledIconButton(onClick = vm::togglePlay, modifier = Modifier.size(56.dp)) {
                    Icon(
                        painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(32.dp),
                    )
                }
                IconButton(onClick = vm::nextPhrase) {
                    Icon(painterResource(R.drawable.ic_next_phrase), contentDescription = "Next phrase")
                }
                TextButton(
                    onClick = { vm.setSpeed(SPEEDS[(SPEEDS.indexOf(state.speed) + 1).mod(SPEEDS.size)]) },
                    modifier = Modifier.semantics { contentDescription = "Playback speed ${state.speed}x" },
                ) { Text("${state.speed}x") }
            }
        }
    }
}

/** Starts [app] from this activity, so a popup-style app (e.g. Translate) shows over the player. */
private fun openWith(context: Context, app: TextApp, text: String) {
    try {
        context.startActivity(TextApps.intent(app, text))
    } catch (e: ActivityNotFoundException) {
        DebugLog.w("Lookup", "${app.label} is no longer installed", e)
    }
}
