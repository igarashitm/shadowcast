package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage

/** Podcast or episode artwork, square with rounded corners; a placeholder while loading or when missing. */
@Composable
fun Artwork(url: String?, size: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(size / 8)
    val box = modifier.size(size).clip(shape)
    if (url == null) {
        Placeholder(size, box)
        return
    }
    SubcomposeAsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = box,
        loading = { Placeholder(size, Modifier) },
        error = { Placeholder(size, Modifier) },
    )
}

@Composable
private fun Placeholder(size: Dp, modifier: Modifier) {
    Box(
        modifier.size(size).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text("♪", color = MaterialTheme.colorScheme.onSecondaryContainer, fontSize = (size.value / 2.5f).sp)
    }
}

val ListArtworkSize = 48.dp
