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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import io.github.igarashitm.shadowcast.transcript.SampleTranscript
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import io.github.igarashitm.shadowcast.transcript.activeWordIndex
import kotlinx.coroutines.delay

private const val POSITION_POLL_MS = 50L
private const val REWIND_MS = 3_000L
private val SPEEDS = listOf(0.75f, 0.85f, 1.0f)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShadowingScreen() {
    val context = LocalContext.current

    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(player) {
        onDispose { player.release() }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var speedIndex by remember { mutableIntStateOf(SPEEDS.lastIndex) }
    var activeIndex by remember { mutableIntStateOf(-1) }
    // Placeholder until a Transcriber is wired up (milestone 2).
    val words: List<TranscriptWord> by remember { mutableStateOf(SampleTranscript.words) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // Follow playback: find the word under the playhead every ~50 ms while playing.
    LaunchedEffect(isPlaying, words) {
        while (isPlaying) {
            activeIndex = activeWordIndex(words, player.currentPosition)
            delay(POSITION_POLL_MS)
        }
    }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        // Keep read access across app restarts so the episode can be reopened later.
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.play()
    }

    Scaffold(
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = {
                        player.seekTo((player.currentPosition - REWIND_MS).coerceAtLeast(0L))
                    }) { Text("-3s") }

                    Button(onClick = {
                        if (player.isPlaying) player.pause() else player.play()
                    }) { Text(if (isPlaying) "Pause" else "Play") }

                    OutlinedButton(onClick = {
                        speedIndex = (speedIndex + 1) % SPEEDS.size
                        player.setPlaybackSpeed(SPEEDS[speedIndex])
                    }) { Text("${SPEEDS[speedIndex]}x") }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Button(onClick = { audioPicker.launch(arrayOf("audio/*")) }) {
                Text("Open audio file")
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Tap any word to jump there and play.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                words.forEach { word ->
                    val isActive = word.index == activeIndex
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
                                if (isActive) MaterialTheme.colorScheme.primaryContainer
                                else Color.Transparent
                            )
                            .clickable {
                                // Update the highlight immediately rather than waiting for the next poll.
                                activeIndex = word.index
                                player.seekTo(word.startMs)
                                player.play()
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}
