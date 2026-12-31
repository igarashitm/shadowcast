package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.asr.AsrModel
import io.github.igarashitm.shadowcast.asr.ModelAdvisor

/** The first-use prompt (#40): download a Parakeet model, the recommended one chosen at first. */
@Composable
fun ModelOfferDialog(offer: ModelOffer, onChoose: (AsrModel) -> Unit, onDecline: () -> Unit) {
    var selected by remember(offer) { mutableStateOf(ModelAdvisor.RECOMMENDED) }
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text(stringResource(R.string.player_model_offer_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(
                        if (offer.withGeminiNano) {
                            R.string.player_model_offer_text_gemini
                        } else {
                            R.string.player_model_offer_text
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                for (model in offer.models) {
                    Row(
                        Modifier.fillMaxWidth().clickable { selected = model }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = model == selected, onClick = { selected = model })
                        Column(Modifier.padding(start = 8.dp)) {
                            val title = modelTitle(model)
                            Text(
                                if (model == ModelAdvisor.RECOMMENDED) {
                                    stringResource(R.string.player_model_recommended, title)
                                } else {
                                    title
                                },
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                modelDetail(model),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Text(
                    stringResource(R.string.player_model_offer_footer, modelAdvice(offer.caution)),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onChoose(selected) }) { Text(stringResource(R.string.common_download)) }
        },
        dismissButton = { TextButton(onClick = onDecline) { Text(stringResource(R.string.common_not_now)) } },
    )
}

/** A note about the transcription engine, with a switch to the smaller model when it helps. */
@Composable
fun EngineNoteRow(note: EngineNote, onUseSmaller: () -> Unit, onDismiss: () -> Unit) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(note.text.asString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        Row {
            if (note.offersSmallerModel) {
                TextButton(onClick = onUseSmaller) {
                    Text(stringResource(R.string.player_use_standard))
                }
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_dismiss)) }
        }
    }
}
