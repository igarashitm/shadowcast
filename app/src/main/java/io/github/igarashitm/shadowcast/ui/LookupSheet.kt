package io.github.igarashitm.shadowcast.ui

import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.ai.LlmChoice
import io.github.igarashitm.shadowcast.dictionary.DictionaryPackInfo
import io.github.igarashitm.shadowcast.language.JapaneseReading
import io.github.igarashitm.shadowcast.lookup.AnswerLine
import io.github.igarashitm.shadowcast.lookup.AnswerNote
import io.github.igarashitm.shadowcast.lookup.AnswerSection
import io.github.igarashitm.shadowcast.lookup.DictionaryAnswer
import io.github.igarashitm.shadowcast.lookup.LookupAudio
import io.github.igarashitm.shadowcast.lookup.LookupCard
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupMessage
import io.github.igarashitm.shadowcast.lookup.LookupRequest
import io.github.igarashitm.shadowcast.lookup.LookupSource
import io.github.igarashitm.shadowcast.lookup.LookupStack
import io.github.igarashitm.shadowcast.lookup.LookupStatus
import io.github.igarashitm.shadowcast.lookup.SecondLanguage
import io.github.igarashitm.shadowcast.lookup.wordNear
import io.github.igarashitm.shadowcast.speaker.ModelState
import io.github.igarashitm.shadowcast.transcript.WordSelection

/** What the lookup sheet can ask of its owner; words are addressed by answer line and word index. */
class LookupSheetActions(
    val onLanguage: (LookupLanguage) -> Unit,
    val onBack: () -> Unit,
    val onBackTo: (Int) -> Unit,
    val onWordLongPress: (line: Int, word: Int) -> Unit,
    val onWordDrag: (line: Int, word: Int) -> Unit,
    val onLookUpSelection: () -> Unit,
    val onClearSelection: () -> Unit,
    val onPlayHere: () -> Unit,
    val onSpeak: () -> Unit,
    val onAcceptOffer: () -> Unit,
    val onDismissOffer: () -> Unit,
    val onAcceptLlmOffer: () -> Unit = {},
    val onDismissLlmOffer: () -> Unit = {},
    val onDismiss: () -> Unit,
    /** Downloads the card's missing dictionary pack; the lookup runs again once it's installed. */
    val onDownloadPack: (DictionaryPackInfo) -> Unit = {},
    /** Opens Settings, from the "Limited" indicator's explanation. */
    val onOpenSettings: () -> Unit = {},
    /** Switches the 📖 card to chip n of the selection's words and phrases (#87). */
    val onDictionaryChip: (Int) -> Unit = {},
)

/**
 * The lookup sheet. Shows the top card of [stack]; long-pressing and dragging over its answer
 * selects words to look up as a further card. Back (the arrow or the system gesture) returns to
 * the card below, and the trail jumps further back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LookupSheet(
    stack: LookupStack,
    actions: LookupSheetActions,
    offer: DictionaryPackInfo? = null,
    note: LookupNote? = null,
    llmOffer: LlmChoice.Offer? = null,
    llmState: ModelState? = null,
    packStates: Map<String, ModelState> = emptyMap(),
    /** "As said here" is looking for the words in the audio. */
    findingHere: Boolean = false,
    /**
     * Debug test (#89): hands the top card's question to the Gemini app, or null where that isn't
     * offered (release builds, or Gemini can't be opened in the chosen style).
     */
    askGemini: ((LookupRequest) -> Unit)? = null,
    /** With [askGemini], another language to offer asking a card's question in, or null for none. */
    secondLanguage: (LookupRequest) -> LookupLanguage? = { null },
) {
    val context = LocalContext.current
    var choosing by remember { mutableStateOf(false) }
    var explainingLimited by remember { mutableStateOf(false) }
    val card = stack.top
    val limited = card.limited
    val askButtons: (@Composable () -> Unit)? = askGemini?.let { ask ->
        { AskGeminiButtons(card.request, secondLanguage(card.request), ask) }
    }
    val missingPack = card.missingPack.takeIf { limited != null }
    if (explainingLimited && limited != null) {
        LimitedDialog(limited, actions, onDismiss = { explainingLimited = false })
    }
    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    ModalBottomSheet(
        onDismissRequest = actions.onDismiss,
        modifier = Modifier.settlingWhenStuck(sheet),
        sheetState = sheet,
    ) {
        BackHandler(enabled = stack.canGoBack, onBack = actions.onBack)
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            if (stack.canGoBack) Trail(stack.trail, actions.onBackTo)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (stack.canGoBack) {
                    val back = stringResource(R.string.player_lookup_back)
                    IconButton(
                        onClick = actions.onBack,
                        modifier = Modifier.semantics {
                            contentDescription = back
                        },
                    ) {
                        Text("←", style = MaterialTheme.typography.titleLarge)
                    }
                }
                Text(
                    stringResource(
                        R.string.player_quoted,
                        JapaneseReading.withReading(card.request.expression, card.request.reading),
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
                if (limited != null && !card.hasSections) {
                    AssistChip(
                        onClick = { explainingLimited = true },
                        label = { Text("ⓘ " + stringResource(R.string.player_lookup_limited)) },
                    )
                }
                Box {
                    TextButton(onClick = { choosing = true }) { Text(card.request.answer.displayName) }
                    DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                        for (language in LookupLanguage.ALL) {
                            DropdownMenuItem(text = { Text(language.displayName) }, onClick = {
                                choosing = false
                                if (language != card.request.answer) actions.onLanguage(language)
                            })
                        }
                    }
                }
            }
            Hearing(card.request, findingHere, actions)
            when (note) {
                null -> Unit

                LookupNote.NoTtsEngine -> Text(
                    stringResource(R.string.player_no_tts_engine),
                    style = MaterialTheme.typography.bodySmall,
                )

                is LookupNote.InstallVoice -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.player_no_voice, PlayerText.languageName(note.language)),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA,
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }) { Text(stringResource(R.string.player_install_voice)) }
                }
            }
            if (missingPack != null) {
                DictionaryCard(missingPack, packStates[missingPack.id], actions)
            } else {
                offer?.let { DictionaryOfferRow(it, actions) }
            }
            llmOffer?.let { LlmOfferRow(it, llmState, actions) }
            if (limited != null && limited.failure && card.status !is LookupStatus.Unavailable) {
                Text(
                    PlayerText.lookup(limited).asString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            when (val status = card.status) {
                LookupStatus.Loading -> Progress(stringResource(R.string.player_looking_up))

                LookupStatus.DownloadingModel -> Progress(stringResource(R.string.player_downloading_gemini))

                is LookupStatus.DownloadingTranslation -> Progress(
                    stringResource(
                        R.string.player_downloading_lookup_translation,
                        PlayerText.languageName(status.language),
                    ),
                )

                is LookupStatus.Answer -> {
                    val chipOn = limitedSection(status.sections).takeIf { limited != null }
                    val inContext = status.sections.indexOfFirst {
                        it is AnswerSection.Explanation || it is AnswerSection.InContext ||
                            it is AnswerSection.Sentence
                    }
                    var first = 0
                    status.sections.forEachIndexed { i, section ->
                        SectionCard(
                            section,
                            first,
                            stack,
                            enabled = status.done,
                            onLimited = { explainingLimited = true }.takeIf { i == chipOn },
                            actions = actions,
                            footer = askButtons?.takeIf { i == inContext },
                        )
                        first += section.lines.size
                    }
                    val asking = status.sections.lastOrNull()?.let(::isAsking) == true
                    if (!status.done && !asking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                    if (inContext < 0 && status.done) askButtons?.invoke()
                }

                is LookupStatus.NoEntry -> {
                    val onLimited = { explainingLimited = true }.takeIf { limited != null }
                    if (missingPack == null) {
                        SheetCard(
                            MaterialTheme.colorScheme.surfaceContainerLow,
                            onLimited.takeIf { status.translation.isEmpty() },
                            header = { SectionHeader("📖", stringResource(R.string.player_section_dictionary_plain)) },
                        ) {
                            Text(
                                stringResource(R.string.player_no_entry, status.expression) +
                                    if (status.multiWord) {
                                        " " + stringResource(R.string.player_no_entry_fewer_words)
                                    } else {
                                        ""
                                    },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    if (status.translation.isNotEmpty()) {
                        SectionCard(
                            status.translatedBy?.let { AnswerSection.Sentence(it, status.translation) }
                                ?: AnswerSection.Translation(status.translation),
                            0,
                            stack,
                            enabled = true,
                            onLimited = onLimited,
                            actions = actions,
                        )
                    }
                    askButtons?.invoke()
                }

                is LookupStatus.Unavailable -> {
                    SelectionContainer {
                        Text(
                            PlayerText.lookup(status.message).asString(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    askButtons?.invoke()
                }
            }
        }
    }
}

/** Whether the card shows sections, whose headers carry the Limited indicator instead of the title row. */
private val LookupCard.hasSections: Boolean
    get() = when (val status = status) {
        is LookupStatus.Answer -> status.sections.isNotEmpty()
        is LookupStatus.NoEntry -> true
        else -> false
    }

/**
 * The section whose header shows the Limited indicator: the one answering in Gemini Nano's place
 * (an on-device model's explanation or a translation), else the last one.
 */
private fun limitedSection(sections: List<AnswerSection>): Int =
    sections.indexOfLast { it !is AnswerSection.Dictionary }.takeIf { it >= 0 } ?: sections.lastIndex

/** A model's section still being asked for: nothing but notes in it yet, and not one handed to Gemini (#89). */
private fun isAsking(section: AnswerSection): Boolean =
    (section is AnswerSection.Explanation || section is AnswerSection.Sentence) &&
        section.lines.all { it.note != null } &&
        section.lines.none { it.note == AnswerNote.AskedGemini }

/**
 * One section of the answer as its own card, under a header naming its source: the dictionary
 * (with its attribution as the footer), the explanation in context from a model (tinted, as it
 * reads the sentence rather than the word alone), or a translation. [first] is the number of its
 * first line among all the card's lines, as selections count them.
 */
@Composable
private fun SectionCard(
    section: AnswerSection,
    first: Int,
    stack: LookupStack,
    enabled: Boolean,
    onLimited: (() -> Unit)?,
    actions: LookupSheetActions,
    footer: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val container = when (section) {
        is AnswerSection.Explanation, is AnswerSection.InContext -> colors.secondaryContainer.copy(alpha = 0.45f)
        else -> colors.surfaceContainerLow
    }
    val asking = isAsking(section)
    SheetCard(
        container,
        onLimited,
        header = {
            when (section) {
                is AnswerSection.Dictionary -> SectionHeader(
                    "📖",
                    if (section.pack.isEmpty()) {
                        stringResource(R.string.player_section_dictionary_plain)
                    } else {
                        stringResource(R.string.player_section_dictionary, section.pack)
                    },
                )

                is AnswerSection.Explanation -> SectionHeader(
                    "✦",
                    if (asking) askingText(section.source) else explanationTitle(section.source),
                    progress = asking,
                )

                is AnswerSection.Translation -> SectionHeader("⇄", stringResource(R.string.player_section_translation))

                is AnswerSection.InContext -> SectionHeader("✦", senseInContextTitle(section.source))

                is AnswerSection.Sentence -> SectionHeader(
                    "⇄",
                    if (asking) stringResource(R.string.player_translating_sentence) else sentenceTitle(section.source),
                    progress = asking,
                )
            }
        },
    ) {
        if (section is AnswerSection.Dictionary && section.chips.isNotEmpty()) {
            DictionaryChipRow(section, actions.onDictionaryChip)
        }
        section.lines.forEachIndexed { i, line ->
            val index = first + i
            val selected = stack.selection?.takeIf { it.line == index }?.words
            AnswerText(line, selected, enabled = enabled, index = index, actions = actions)
        }
        val attribution = when (section) {
            is AnswerSection.Dictionary -> section.attribution
            is AnswerSection.InContext -> section.attribution
            else -> ""
        }
        if (attribution.isNotEmpty()) {
            Text(
                attribution,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
        footer?.invoke()
    }
}

/**
 * The Debug-only "Ask Gemini (test)" button (#89), and one asking the same in the [second] language
 * when there is one. The test's label stays English like the Debug screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskGeminiButtons(request: LookupRequest, second: LookupLanguage?, ask: (LookupRequest) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
        second?.let {
            TextButton(onClick = { ask(request.copy(answer = it)) }) { Text(SecondLanguage.label(it)) }
        }
        TextButton(onClick = { ask(request) }) { Text("Ask Gemini (test)") }
    }
}

/** The selection's words and phrases as chips (#87): the selected one marked, those without an entry disabled. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DictionaryChipRow(section: AnswerSection.Dictionary, onChoose: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 4.dp)) {
        section.chips.forEachIndexed { i, chip ->
            FilterChip(
                selected = i == section.selected,
                onClick = { onChoose(i) },
                enabled = chip.hasEntry,
                label = { Text(chip.text) },
            )
        }
    }
}

@Composable
private fun askingText(source: LookupSource): String = when (source) {
    LookupSource.GeminiNano -> stringResource(R.string.player_asking_gemini)
    is LookupSource.OnDevice -> stringResource(R.string.player_asking_model, source.name)
    LookupSource.Other -> stringResource(R.string.player_looking_up)
}

@Composable
private fun senseInContextTitle(source: LookupSource): String = when (source) {
    LookupSource.GeminiNano -> stringResource(R.string.player_section_sense_in_context, GEMINI_NANO)
    is LookupSource.OnDevice -> stringResource(R.string.player_section_sense_in_context, source.name)
    LookupSource.Other -> stringResource(R.string.player_section_sense_in_context_plain)
}

@Composable
private fun explanationTitle(source: LookupSource): String = when (source) {
    LookupSource.GeminiNano -> stringResource(R.string.player_section_explanation, GEMINI_NANO)
    is LookupSource.OnDevice -> stringResource(R.string.player_section_explanation, source.name)
    LookupSource.Other -> stringResource(R.string.player_section_explanation_plain)
}

@Composable
private fun sentenceTitle(source: LookupSource): String =
    stringResource(R.string.player_section_sentence, (source as? LookupSource.OnDevice)?.name ?: GEMINI_NANO)

private const val GEMINI_NANO = "Gemini Nano"

/** A card of the sheet with a small [header] row, the Limited indicator at its end when [onLimited] is given. */
@Composable
private fun SheetCard(
    container: Color,
    onLimited: (() -> Unit)?,
    header: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = container),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { header() }
                if (onLimited != null) {
                    TextButton(onClick = onLimited) {
                        Text("ⓘ " + stringResource(R.string.player_lookup_limited))
                    }
                }
            }
            body()
        }
    }
}

/** A section's small, muted title: an [icon] character and its [title], with a spinner while [progress]. */
@Composable
private fun SectionHeader(icon: String, title: String, progress: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Text(icon, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 6.dp))
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (progress) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.padding(start = 8.dp).size(14.dp))
        }
    }
}

/**
 * ▶ As said here (the words' span from the episode) and, for one or two words, ▶ Standard (a
 * text-to-speech voice of their language), #65.
 */
@Composable
private fun Hearing(request: LookupRequest, finding: Boolean, actions: LookupSheetActions) {
    val here = request.clip != null
    val standard = LookupAudio.speakable(
        if (request.wordCount >
            0
        ) {
            request.wordCount
        } else {
            request.expression.split(' ').size
        },
    )
    if (!here && !standard) return
    Row {
        if (here) SpeakButton(stringResource(R.string.player_as_said_here), actions.onPlayHere, working = finding)
        if (standard) SpeakButton(stringResource(R.string.player_standard_voice), actions.onSpeak)
    }
}

/**
 * A pronunciation button: the speaker icon and its [label], which is also what TalkBack reads.
 * While [working] it shows a spinner instead of the icon and takes no taps.
 */
@Composable
private fun SpeakButton(label: String, onClick: () -> Unit, working: Boolean = false) {
    val finding = stringResource(R.string.player_finding_words)
    TextButton(
        onClick = onClick,
        enabled = !working,
        modifier = if (working) Modifier.semantics { stateDescription = finding } else Modifier,
    ) {
        if (working) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
        } else {
            Icon(painterResource(R.drawable.ic_volume_up), contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Text(label, modifier = Modifier.padding(start = 6.dp))
    }
}

/**
 * Why the card has the "Limited" indicator: Gemini Nano is off, not on this device or failing, so
 * the dictionary, a translation or the on-device model answers. Settings has the switch and the models.
 */
@Composable
private fun LimitedDialog(reason: LookupMessage, actions: LookupSheetActions, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.player_lookup_limited_title)) },
        text = {
            Text(
                stringResource(
                    when (reason) {
                        LookupMessage.GeminiOff -> R.string.player_lookup_limited_off
                        LookupMessage.GeminiNotResponding -> R.string.player_lookup_limited_not_responding
                        LookupMessage.OnDeviceModelFailed -> R.string.player_lookup_limited_on_device_failed
                        else -> R.string.player_lookup_limited_unavailable
                    },
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                actions.onOpenSettings()
            }) { Text(stringResource(R.string.player_lookup_open_settings)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok)) } },
    )
}

/**
 * Without Gemini Nano and without the dictionary this lookup would use, the explanation area
 * offers the pack, with its download's progress; the lookup runs again once it's installed.
 */
@Composable
private fun DictionaryCard(pack: DictionaryPackInfo, state: ModelState?, actions: LookupSheetActions) {
    val size = stringResource(R.string.common_megabytes, Formats.megabytes(pack.bytes))
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            when (state) {
                is ModelState.Downloading -> {
                    Text(
                        stringResource(
                            R.string.player_dictionary_card_downloading,
                            pack.name,
                            (100 * state.bytes / (state.total ?: pack.bytes).coerceAtLeast(1)).toInt(),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }

                else -> {
                    Text(
                        stringResource(
                            if (state is ModelState.Failed) {
                                R.string.player_dictionary_card_failed
                            } else {
                                R.string.player_dictionary_card
                            },
                            pack.name,
                            size,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = { actions.onDownloadPack(pack) }, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(R.string.common_download))
                    }
                }
            }
        }
    }
}

/** The first lookup's offer to download the dictionary it would use (#50, #65). */
@Composable
private fun DictionaryOfferRow(pack: DictionaryPackInfo, actions: LookupSheetActions) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(
            stringResource(
                R.string.player_dictionary_offer,
                pack.name,
                stringResource(R.string.common_megabytes, Formats.megabytes(pack.bytes)),
            ),
            style = MaterialTheme.typography.bodySmall,
        )
        Row {
            TextButton(onClick = actions.onAcceptOffer) { Text(stringResource(R.string.common_download)) }
            TextButton(onClick = actions.onDismissOffer) { Text(stringResource(R.string.common_not_now)) }
        }
    }
}

/**
 * The card's offer of an on-device model (#43): the general one at first use, or one better for
 * the lookup's language, or the one that translates the sentence. Its download shows here, and the word is explained once it's done.
 */
@Composable
private fun LlmOfferRow(offer: LlmChoice.Offer, state: ModelState?, actions: LookupSheetActions) {
    val size = stringResource(R.string.common_megabytes, Formats.megabytes(offer.model.downloadBytes))
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            when (state) {
                is ModelState.Downloading -> stringResource(
                    R.string.player_llm_downloading,
                    offer.model.name,
                    (100 * state.bytes / (state.total ?: offer.model.downloadBytes).coerceAtLeast(1)).toInt(),
                )

                is ModelState.Failed -> stringResource(R.string.player_llm_failed, offer.model.name)

                else -> when (offer) {
                    is LlmChoice.Offer.FirstUse -> stringResource(
                        R.string.player_llm_offer_first,
                        offer.model.name,
                        size,
                    )

                    is LlmChoice.Offer.BetterFor -> stringResource(
                        R.string.player_llm_offer_language,
                        offer.model.name,
                        PlayerText.languageName(offer.language),
                        size,
                    )

                    is LlmChoice.Offer.Translator -> stringResource(
                        R.string.player_llm_offer_translator,
                        offer.model.name,
                        size,
                        offer.model.licence,
                    )
                }
            },
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        if (state !is ModelState.Downloading) {
            TextButton(onClick = actions.onAcceptLlmOffer) { Text(stringResource(R.string.common_download)) }
            TextButton(onClick = actions.onDismissLlmOffer) { Text("✕") }
        }
    }
}

@Composable
private fun Progress(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium)
    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Trail(trail: List<String>, onBackTo: (Int) -> Unit) {
    FlowRow {
        trail.forEachIndexed { i, expression ->
            if (i >
                0
            ) {
                Text(
                    " › ",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
            if (i < trail.lastIndex) {
                TextButton(onClick = {
                    onBackTo(i)
                }) { Text(expression, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            } else {
                Text(
                    expression,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }
    }
}

/**
 * One answer line. When [enabled] and written in a language, a long-press (and an optional drag)
 * selects its words, and lifting the finger or mouse button looks them up as a further card.
 */
@Composable
private fun AnswerText(
    line: AnswerLine,
    selected: WordSelection?,
    enabled: Boolean,
    index: Int,
    actions: LookupSheetActions,
) {
    val prefix = line.label?.let { stringResource(R.string.player_answer_label, it) }.orEmpty()
    val body = line.note?.asString() ?: line.text
    val common = if (line.common) {
        stringResource(R.string.common_separator) + stringResource(R.string.player_dictionary_common)
    } else {
        ""
    }
    val highlight = MaterialTheme.colorScheme.tertiaryContainer
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val text = buildAnnotatedString {
        if (prefix.isNotEmpty()) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(prefix) }
        append(body)
        DictionaryAnswer.senseLabel(body)?.let { label ->
            addStyle(
                SpanStyle(color = muted, fontSize = 0.8.em),
                prefix.length + label.first,
                prefix.length + label.last + 1,
            )
        }
        append(common)
        line.support?.let { support ->
            withStyle(SpanStyle(color = muted, fontSize = 0.9.em)) { append(" ($support)") }
        }
        if (selected != null) {
            val start = prefix.length + line.words[selected.first].first
            val end = prefix.length + line.words[selected.last].last + 1
            addStyle(SpanStyle(background = highlight), start, end)
        }
    }
    if (!enabled || line.language == null || line.words.isEmpty()) {
        PlainAnswerText(text, line.language == null)
        return
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val wordAt = { position: Offset ->
        layout?.let { wordNear(line.words, it.getOffsetForPosition(position) - prefix.length) }
    }
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        onTextLayout = { layout = it },
        modifier = Modifier
            .padding(vertical = 2.dp)
            .pointerInput(line, index) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { position -> wordAt(position)?.let { actions.onWordLongPress(index, it) } },
                    onDrag = { change, _ -> wordAt(change.position)?.let { actions.onWordDrag(index, it) } },
                    onDragEnd = actions.onLookUpSelection,
                    onDragCancel = actions.onClearSelection,
                )
            },
    )
}

@Composable
private fun PlainAnswerText(text: AnnotatedString, note: Boolean) {
    Text(
        text,
        style = if (note) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
        color = if (note) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}
