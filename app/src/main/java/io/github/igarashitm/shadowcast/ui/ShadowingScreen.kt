package io.github.igarashitm.shadowcast.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.activeWordIndex
import kotlinx.coroutines.delay

private const val POSITION_POLL_MS = 50L
private const val REWIND_MS = 3_000L
private val SPEEDS = listOf(0.75f, 0.85f, 1.0f)

@Composable
fun ShadowingScreen(vm: ShadowingViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    var activeIndex by remember { mutableIntStateOf(-1) }

    // Follow playback: find the word under the playhead every ~50 ms while playing.
    LaunchedEffect(state.isPlaying, state.words) {
        activeIndex = activeWordIndex(state.words, vm.player.currentPosition)
        while (state.isPlaying) {
            activeIndex = activeWordIndex(state.words, vm.player.currentPosition)
            delay(POSITION_POLL_MS)
        }
    }
    val activeSegment = state.words.getOrNull(activeIndex)?.segmentIndex ?: -1

    // ML Kit GenAI only runs in the foreground, so keep the screen on while transcribing or playing.
    val view = LocalView.current
    val keepOn = state.isPlaying || state.status is TranscriptStatus.Transcribing ||
        state.status is TranscriptStatus.DownloadingModel
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        // Keep read access across restarts so the episode can be reopened later.
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        activeIndex = -1
        vm.open(uri)
    }

    Scaffold(
        bottomBar = {
            Transport(
                isPlaying = state.isPlaying,
                speed = state.speed,
                onRewind = { vm.rewind(REWIND_MS) },
                onTogglePlay = vm::togglePlay,
                onCycleSpeed = {
                    val next = SPEEDS[(SPEEDS.indexOf(state.speed) + 1).mod(SPEEDS.size)]
                    vm.setSpeed(next)
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = { audioPicker.launch(arrayOf("audio/*")) }) { Text("Open audio file") }
            Spacer(Modifier.height(8.dp))
            StatusLine(state.status)
            Spacer(Modifier.height(8.dp))
            Transcript(
                segments = state.segments,
                activeWordIndex = activeIndex,
                activeSegment = activeSegment,
                autoScroll = state.isPlaying,
                onWordClick = { index, startMs ->
                    // Highlight immediately rather than waiting for the next poll.
                    activeIndex = index
                    vm.seekAndPlay(startMs)
                },
            )
        }
    }
}

@Composable
private fun StatusLine(status: TranscriptStatus) {
    when (status) {
        TranscriptStatus.Idle -> Text("Open a podcast episode to start.", style = MaterialTheme.typography.bodyMedium)
        TranscriptStatus.Preparing -> Text("Preparing transcription…", style = MaterialTheme.typography.bodyMedium)
        TranscriptStatus.DownloadingModel -> {
            Text("Downloading speech model (first time only)…", style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        is TranscriptStatus.Transcribing -> {
            val total = if (status.totalMs > 0) " / ${formatTime(status.totalMs)}" else ""
            Text("Transcribing… ${formatTime(status.processedMs)}$total", style = MaterialTheme.typography.bodyMedium)
            if (status.totalMs > 0) {
                LinearProgressIndicator(
                    progress = { (status.processedMs.toFloat() / status.totalMs).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
        TranscriptStatus.Done -> Unit
        is TranscriptStatus.Failed -> Text(
            "Transcription failed: ${status.message}",
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Transcript(
    segments: List<TranscriptSegment>,
    activeWordIndex: Int,
    activeSegment: Int,
    autoScroll: Boolean,
    onWordClick: (index: Int, startMs: Long) -> Unit,
) {
    val listState = rememberLazyListState()

    // Keep the phrase being spoken on screen, unless the user is scrolling around.
    LaunchedEffect(activeSegment, autoScroll) {
        if (!autoScroll || activeSegment < 0 || listState.isScrollInProgress) return@LaunchedEffect
        val visible = listState.layoutInfo.visibleItemsInfo
        val fullyVisible = visible.dropLast(1).any { it.index == activeSegment }
        if (!fullyVisible) listState.animateScrollToItem((activeSegment - 1).coerceAtLeast(0))
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(segments, key = { it.index }) { segment ->
            val isActiveSegment = segment.index == activeSegment
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (isActiveSegment) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text(
                    formatTime(segment.startMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    segment.words.forEach { word ->
                        val isActive = word.index == activeWordIndex
                        Text(
                            text = word.text,
                            fontSize = 20.sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                            color = if (isActive) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (isActive) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                                )
                                .clickable { onWordClick(word.index, word.startMs) }
                                .padding(horizontal = 3.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Transport(
    isPlaying: Boolean,
    speed: Float,
    onRewind: () -> Unit,
    onTogglePlay: () -> Unit,
    onCycleSpeed: () -> Unit,
) {
    Surface(tonalElevation = 3.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onRewind) { Text("-3s") }
            Button(onClick = onTogglePlay) { Text(if (isPlaying) "Pause" else "Play") }
            OutlinedButton(onClick = onCycleSpeed) { Text("${speed}x") }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = ms / 1000
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
