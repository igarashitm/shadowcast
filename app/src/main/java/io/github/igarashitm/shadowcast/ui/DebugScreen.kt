package io.github.igarashitm.shadowcast.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.lookup.AnswerPath
import io.github.igarashitm.shadowcast.lookup.GeminiStyle
import io.github.igarashitm.shadowcast.lookup.QuestionStyle
import io.github.igarashitm.shadowcast.lookup.SensePickSetting
import io.github.igarashitm.shadowcast.sync.SyncStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugScreen(
    onBack: () -> Unit,
    hasTestPodcast: Boolean,
    onOpenTestPodcast: () -> Unit,
    onTimingReport: () -> Unit,
    onSpeakerReport: () -> Unit,
    /** Logs how the open episode's phrases are cleaned for the translator (#86), on the device only. */
    onTranslationInputReport: () -> Unit = {},
    /** How Gemini Nano's answers reach another lookup language ([AnswerPath] name), or empty for its default (#73). */
    geminiPath: String,
    onGeminiPath: (String) -> Unit,
    /** The answer path every downloadable model uses ([AnswerPath] name), or empty for the catalogue's. */
    answerPath: String = "",
    onAnswerPath: (String) -> Unit = {},
    /** Which models pick the dictionary sense in context (#85); the others explain. */
    sensePick: SensePickSetting = SensePickSetting.DEFAULT,
    onSensePick: (SensePickSetting) -> Unit = {},
    /** The "Ask Gemini" test's settings (#89), in debuggable builds only. */
    askGemini: AskGeminiDebug? = null,
    slowParakeet: Boolean,
    onSlowParakeet: (Boolean) -> Unit,
    centerSpeakers: Boolean,
    onCenterSpeakers: (Boolean) -> Unit,
    benchmark: BenchmarkState?,
    benchmarkActions: BenchmarkActions,
    onOpenBenchmark: () -> Unit,
    llmBenchmark: LlmBenchmarkState? = null,
    llmBenchmarkActions: LlmBenchmarkActions? = null,
    onOpenLlmBenchmark: () -> Unit = {},
    /** The translation benchmark (#88), in debuggable builds only. */
    translationBenchmark: TranslationBenchmarkState? = null,
    translationBenchmarkActions: TranslationBenchmarkActions? = null,
    onOpenTranslationBenchmark: () -> Unit = {},
    sync: SyncStatus? = null,
    /** Loads a dictionary pack from a file (a locally built test pack), like a downloaded one. */
    onLoadDictionary: ((Uri) -> Unit)? = null,
) {
    val dictionaryPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onLoadDictionary?.invoke(it) }
    }
    var showBenchmark by remember { mutableStateOf(false) }
    if (showBenchmark && benchmark != null) {
        AsrBenchmarkDialog(benchmark, benchmarkActions, onDismiss = { showBenchmark = false })
    }
    var showLlmBenchmark by remember { mutableStateOf(false) }
    var showTranslationBenchmark by remember { mutableStateOf(false) }
    if (showTranslationBenchmark && translationBenchmark != null && translationBenchmarkActions != null) {
        TranslationBenchmarkDialog(
            translationBenchmark,
            translationBenchmarkActions,
            onDismiss = { showTranslationBenchmark = false },
        )
    }
    if (showLlmBenchmark && llmBenchmark != null && llmBenchmarkActions != null) {
        LlmBenchmarkDialog(llmBenchmark, llmBenchmarkActions, onDismiss = { showLlmBenchmark = false })
    }
    val context = LocalContext.current
    val lines by DebugLog.lines.collectAsStateWithLifecycle()
    val enabled by DebugLog.enabled.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    FollowNewLines(listState, lines)

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Back") } },
                title = { Text("Debug") },
            )
        },
    ) { padding ->
        // One list, so every control can be reached however short the window is.
        SelectionContainer(Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp)) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                notSelectable {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Show diagnostics on player screen", Modifier.weight(1f))
                        Switch(checked = enabled, onCheckedChange = { DebugLog.setEnabled(context, it) })
                    }
                    AnswerPathRow(
                        "Lookups: answer path for Gemini Nano",
                        "Default (by language)",
                        geminiPath,
                        onGeminiPath,
                    )
                    AnswerPathRow(
                        "Lookups: answer path for on-device models",
                        "Default (the catalogue's)",
                        answerPath,
                        onAnswerPath,
                    )
                    ChoiceRow(
                        "Lookups: pick a dictionary sense in context (#85)",
                        SensePickSetting.entries,
                        sensePick,
                        { SENSE_PICK_LABELS.getValue(it) },
                        onSensePick,
                    )
                    askGemini?.let { AskGeminiRows(it) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Parakeet: count recognition as 10× slower (tries the speed note)",
                            Modifier.weight(1f),
                        )
                        Switch(checked = slowParakeet, onCheckedChange = onSlowParakeet)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Speakers: center embeddings on the episode's mean in the final pass",
                            Modifier.weight(1f),
                        )
                        Switch(checked = centerSpeakers, onCheckedChange = onCenterSpeakers)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Button(onClick = { copyToClipboard(context, fullReport(context)) }) { Text("Copy all") }
                        OutlinedButton(onClick = { share(context, fullReport(context)) }) { Text("Share") }
                        TextButton(onClick = DebugLog::clear) { Text("Clear") }
                    }
                    OutlinedButton(onClick = onTranslationInputReport) {
                        Text("Translation input report (open episode)")
                    }
                    if (onLoadDictionary != null) {
                        OutlinedButton(onClick = { dictionaryPicker.launch(arrayOf("*/*")) }) {
                            Text("Load dictionary pack from file…")
                        }
                    }
                    if (hasTestPodcast) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        ) {
                            OutlinedButton(onClick = onOpenTestPodcast) { Text("Open test podcast") }
                            OutlinedButton(onClick = onTimingReport) { Text("Timing report") }
                        }
                    } else {
                        Text(
                            "Test podcast not bundled in this build (generate it with scripts/test-podcast).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (benchmark != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    onOpenBenchmark()
                                    showBenchmark = true
                                },
                            ) { Text("ASR benchmark…") }
                            OutlinedButton(onClick = onSpeakerReport) { Text("Speaker report") }
                        }
                    }
                    if (llmBenchmark != null) {
                        OutlinedButton(
                            onClick = {
                                onOpenLlmBenchmark()
                                showLlmBenchmark = true
                            },
                            modifier = Modifier.padding(bottom = 4.dp),
                        ) { Text("LLM lookup benchmark…") }
                    }
                    if (translationBenchmark != null) {
                        OutlinedButton(
                            onClick = {
                                onOpenTranslationBenchmark()
                                showTranslationBenchmark = true
                            },
                            modifier = Modifier.padding(bottom = 4.dp),
                        ) { Text("Translation benchmark…") }
                    }
                    sync?.lastReadAt?.let { readAt ->
                        Text(
                            syncText(sync, readAt),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                }
                notSelectable {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Text("Debug log", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${lines.size} lines · long-press to select text",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(lines) { line ->
                    Text(
                        line,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}

/**
 * Keeps the newest line in view while the end of the list is: opening the page, or reading the
 * controls or an earlier line, isn't disturbed by a new one.
 */
@Composable
private fun FollowNewLines(state: LazyListState, lines: List<String>) {
    var itemsBefore by remember { mutableIntStateOf(LOG_START + lines.size) }
    LaunchedEffect(lines) {
        val lastVisible = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        val atEnd = state.canScrollBackward && lastVisible >= itemsBefore - 1
        itemsBefore = LOG_START + lines.size
        if (atEnd && lines.isNotEmpty()) state.scrollToItem(itemsBefore - 1)
    }
}

/** One item of the page's list outside the text selection, which is for the log's lines. */
private fun LazyListScope.notSelectable(content: @Composable () -> Unit) {
    item {
        DisableSelection {
            Column { content() }
        }
    }
}

/** The list's items before the first log line: the controls and the log's heading. */
private const val LOG_START = 2

private fun syncText(sync: SyncStatus, readAt: Long): String {
    val devices = sync.lastRead.joinToString("\n") { "· " + it.describe() }.ifEmpty { "· no devices yet" }
    return "Sync file, last read ${Formats.dateTime(readAt)} " +
        "(each device's latest write, as old as it was then):\n$devices"
}

private fun fullReport(context: Context): String =
    "Shadowcast debug log\n${DebugLog.deviceInfo(context)}\n\n${DebugLog.text()}"

internal fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText("Shadowcast", text))
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Shadowcast debug log")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, "Share debug log"))
}

private val SENSE_PICK_LABELS = mapOf(
    SensePickSetting.DEFAULT to "Default (by model)",
    SensePickSetting.ON to "On",
    SensePickSetting.OFF to "Off",
)

private val PATH_LABELS = mapOf(
    AnswerPath.ENGLISH_ML_KIT to "English + ML Kit",
    AnswerPath.ENGLISH_SELF to "English + the model's translation",
    AnswerPath.DIRECT to "Direct",
)

/**
 * Overrides an answer path, for comparing them in real use (#73). [value] is an [AnswerPath] name,
 * or empty for the default, listed first as [default].
 */
@Composable
private fun AnswerPathRow(title: String, default: String, value: String, onChoose: (String) -> Unit) {
    val choices = listOf("" to default) + PATH_LABELS.map { (path, label) -> path.name to label }
    ChoiceRow(title, choices, choices.firstOrNull { it.first == value } ?: (value to value), { it.second }) {
        onChoose(it.first)
    }
}

/** A setting with a few [choices], each shown as its [label]: the chosen one opens a menu of them all. */
@Composable
private fun <T> ChoiceRow(title: String, choices: List<T>, chosen: T, label: (T) -> String, onChoose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Box {
            TextButton(onClick = { open = true }) { Text(label(chosen)) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (choice in choices) {
                    DropdownMenuItem(text = { Text(label(choice)) }, onClick = {
                        open = false
                        onChoose(choice)
                    })
                }
            }
        }
    }
}

/** The Debug screen's "Ask Gemini" test settings (#89) and what changing them does. */
class AskGeminiDebug(
    val style: GeminiStyle,
    val onStyle: (GeminiStyle) -> Unit,
    val question: QuestionStyle,
    val onQuestion: (QuestionStyle) -> Unit,
    val pause: Boolean,
    val onPause: (Boolean) -> Unit,
)

/** How the lookup card's "Ask Gemini (test)" opens Gemini, what it asks, and whether playback pauses first (#89). */
@Composable
private fun AskGeminiRows(debug: AskGeminiDebug) {
    ChoiceRow("Lookups: open Ask Gemini (test) as", GeminiStyle.entries, debug.style, { it.label }, debug.onStyle)
    ChoiceRow(
        "Lookups: question for Ask Gemini (test)",
        QuestionStyle.entries,
        debug.question,
        { it.label },
        debug.onQuestion,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Pause when asking Gemini", Modifier.weight(1f))
        Switch(checked = debug.pause, onCheckedChange = debug.onPause)
    }
}
