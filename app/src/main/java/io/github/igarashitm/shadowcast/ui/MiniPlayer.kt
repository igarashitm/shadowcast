package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.R

/** The episode playing while browsing: tap to open the full player, ✕ to stop. */
@Composable
fun MiniPlayer(state: PlayerState, onExpand: () -> Unit, onTogglePlay: () -> Unit, onClose: () -> Unit) {
    val episode = state.episode ?: return
    Surface(tonalElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding()) {
            val duration = episode.durationMs
            if (duration > 0) {
                LinearProgressIndicator(
                    progress = { (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onExpand).padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(episode.artworkUrl, 40.dp, Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        episode.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        Formats.clock(state.positionMs) + if (duration > 0) " / ${Formats.clock(duration)}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onTogglePlay) {
                    Text(stringResource(if (state.isPlaying) R.string.common_pause else R.string.common_play))
                }
                TextButton(onClick = onClose) { Text("✕") }
            }
        }
    }
}
