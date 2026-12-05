package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.dictionary.DictionaryPackInfo

/**
 * Asks once whether to download a bilingual dictionary after the user chose a lookup language for
 * content in another language (#82), from the lookup card or Settings. "Not now" is remembered for
 * the pack; the lookup card still offers it quietly.
 */
@Composable
fun DictionaryPackOfferDialog(pack: DictionaryPackInfo, onDownload: () -> Unit, onNotNow: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNotNow,
        text = {
            Text(
                stringResource(
                    R.string.dictionary_pack_offer,
                    PlayerText.languageName(pack.sourceLanguage),
                    PlayerText.languageName(pack.targetLanguage),
                    stringResource(R.string.common_megabytes, Formats.megabytes(pack.bytes)),
                ),
            )
        },
        confirmButton = { TextButton(onClick = onDownload) { Text(stringResource(R.string.common_download)) } },
        dismissButton = { TextButton(onClick = onNotNow) { Text(stringResource(R.string.common_not_now)) } },
    )
}
