package io.github.igarashitm.shadowcast.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.sync.SyncError
import io.github.igarashitm.shadowcast.sync.SyncStatus

/** Settings › Sync: the sync file and its status, from [io.github.igarashitm.shadowcast.sync.DeviceSync]. */
class SyncSettingsState(
    val enabled: Boolean,
    val status: SyncStatus,
    val onUseFile: (Uri) -> Unit,
    val onSyncNow: () -> Unit,
    val onStop: () -> Unit,
)

/**
 * Sync between devices (#70, experimental): create a sync file in Drive (or any storage app) on
 * one device and choose the same file on the others. The app keeps read and write access to it.
 */
@Composable
fun SyncSection(state: SyncSettingsState) {
    val keep = rememberKeepSyncFile(state.onUseFile)
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json"), keep)
    val choose = rememberSyncFilePicker(state.onUseFile)
    val status = state.status
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(
            stringResource(R.string.settings_sync_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.enabled) {
            Text(
                stringResource(
                    R.string.settings_sync_file,
                    status.fileName ?: stringResource(R.string.settings_sync_file_unknown),
                ),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(top = 8.dp),
            )
            val line = when {
                status.lastError != null -> syncErrorText(status.lastError)

                status.lastSyncAt != null ->
                    stringResource(R.string.settings_sync_last, Formats.dateTime(status.lastSyncAt))

                else -> stringResource(R.string.settings_sync_never)
            }
            Text(
                line,
                style = MaterialTheme.typography.bodySmall,
                color = if (status.lastError !=
                    null
                ) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (status.running) LinearProgressIndicator(Modifier.padding(top = 4.dp))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            if (state.enabled) {
                OutlinedButton(onClick = state.onSyncNow, enabled = !status.running) {
                    Text(stringResource(R.string.settings_sync_now))
                }
                OutlinedButton(onClick = state.onStop) { Text(stringResource(R.string.settings_sync_stop)) }
            } else {
                OutlinedButton(onClick = { create.launch("shadowcast-sync.json") }) {
                    Text(stringResource(R.string.settings_sync_create))
                }
            }
            val lost = status.lastError == SyncError.LostAccess
            OutlinedButton(onClick = choose) {
                Text(
                    stringResource(
                        when {
                            lost -> R.string.sync_choose_again
                            state.enabled -> R.string.settings_sync_choose_other
                            else -> R.string.settings_sync_choose
                        },
                    ),
                )
            }
        }
    }
}

/** Takes lasting read and write access to a picked sync file, then uses it ([onUseFile]); a refused grant is ignored. */
@Composable
private fun rememberKeepSyncFile(onUseFile: (Uri) -> Unit): (Uri?) -> Unit {
    val context = LocalContext.current
    return { uri: Uri? ->
        if (uri != null) {
            val granted = runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }.isSuccess
            if (granted) onUseFile(uri)
        }
    }
}

/** Opens the document picker for a sync file, from Settings or the lost-access banner; returns what launches it. */
@Composable
fun rememberSyncFilePicker(onUseFile: (Uri) -> Unit): () -> Unit {
    val keep = rememberKeepSyncFile(onUseFile)
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), keep)
    return { choose.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
}

/**
 * Says the app lost access to the sync file (#70), with Choose again: shown on the library so it
 * isn't missed, since syncing stops until the file is chosen again.
 */
@Composable
fun SyncLostAccessBanner(onUseFile: (Uri) -> Unit, modifier: Modifier = Modifier) {
    val choose = rememberSyncFilePicker(onUseFile)
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.settings_sync_error_access),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = choose) { Text(stringResource(R.string.sync_choose_again)) }
        }
    }
}

@Composable
private fun syncErrorText(error: SyncError): String = stringResource(
    when (error) {
        SyncError.LostAccess -> R.string.settings_sync_error_access
        SyncError.FileGone -> R.string.settings_sync_error_gone
        SyncError.NotASyncFile -> R.string.settings_sync_error_format
        SyncError.Failed -> R.string.settings_sync_error_failed
    },
)
