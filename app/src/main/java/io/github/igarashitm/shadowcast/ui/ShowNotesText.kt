package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.feed.ShowNotes

/** Sanitized show notes (see [ShowNotes]); links open in the browser. */
@Composable
fun ShowNotesText(blocks: List<ShowNotes.Block>, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    val link = TextLinkStyles(
        SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline),
    )
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (block in blocks) {
            val text = annotated(block, link)
            when (block.kind) {
                ShowNotes.Kind.Heading -> Text(text, style = MaterialTheme.typography.titleSmall, maxLines = maxLines)

                ShowNotes.Kind.Bullet -> Row {
                    Text("•", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
                    Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = maxLines)
                }

                ShowNotes.Kind.Paragraph -> Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun annotated(block: ShowNotes.Block, link: TextLinkStyles): AnnotatedString = buildAnnotatedString {
    for (span in block.spans) {
        val style = SpanStyle(
            fontWeight = if (span.bold) FontWeight.Bold else null,
            fontStyle = if (span.italic) FontStyle.Italic else null,
        )
        withStyle(style) {
            val url = span.url
            if (url == null) append(span.text) else withLink(LinkAnnotation.Url(url, link)) { append(span.text) }
        }
    }
}
