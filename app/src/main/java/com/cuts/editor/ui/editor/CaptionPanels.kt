package com.cuts.editor.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Palette as PaletteIcon
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cuts.editor.engine.speech.DownloadState
import com.cuts.editor.engine.speech.Languages
import com.cuts.editor.engine.speech.SpeechCatalogue
import com.cuts.editor.engine.speech.SpeechPack
import com.cuts.editor.model.CaptionHighlight
import com.cuts.editor.model.CaptionStyle
import com.cuts.editor.model.Clip
import com.cuts.editor.model.Cue
import com.cuts.editor.model.CueSource
import com.cuts.editor.model.FontChoice
import com.cuts.editor.model.FreeCaption
import com.cuts.editor.model.Project
import com.cuts.editor.model.TextLook
import com.cuts.editor.model.cues
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.formatTime
import com.cuts.editor.model.hasSecondLines
import com.cuts.editor.model.spokenSources
import com.cuts.editor.ui.common.LabeledSlider
import com.cuts.editor.ui.common.PanelFrame
import com.cuts.editor.ui.common.Pill
import com.cuts.editor.ui.common.TextAction
import com.cuts.editor.ui.theme.Palette
import kotlin.math.roundToInt

/** The captions of a project as they will appear, worked out again only when something they depend on changes. */
@Composable
internal fun rememberCues(project: Project): List<Cue> =
    remember(project.clips, project.audio, project.transcripts, project.freeCaptions, project.captionStyle.maxWords) { project.cues() }

internal fun megabytes(bytes: Long): String = "${(bytes / 1_000_000.0).roundToInt()} MB"

// ---------------------------------------------------------------------------------------------
// The caption list

@Composable
internal fun CaptionsPanel(project: Project, vm: EditorViewModel, actions: PanelActions, onDone: () -> Unit) {
    val work by vm.captionWork.collectAsState()
    val cues = rememberCues(project)
    val style = project.captionStyle
    val making = work?.takeIf { vm.captioningThis }

    PanelFrame("Captions", onDone, actions = {
        if (cues.isNotEmpty()) {
            TextAction("Save .srt", { actions.saveSubtitles(project.name.ifBlank { "captions" }) })
            TextAction("Remove all", vm::removeAllCaptions)
        }
    }) {
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (making != null) {
                Column(Modifier.fillMaxWidth().padding(RowPadding), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Listening · ${(making.fraction * 100).roundToInt()}%",
                            color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                        )
                        TextAction("Cancel", vm::cancelCaptions)
                    }
                    LinearProgressIndicator(
                        progress = { making.fraction }, color = Palette.Accent, trackColor = Palette.SurfaceHigh,
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    )
                    Text("You can keep editing. Captions appear when it has heard everything.", color = Palette.TextFaint, fontSize = 12.sp)
                }
            }
            PillRow {
                // Once there are captions, what is wanted most is how they look and whether they show.
                if (cues.isNotEmpty()) {
                    Pill("Style", false, { vm.openPanel(Panel.CAPTION_STYLE) }, icon = Icons.Rounded.PaletteIcon)
                    Pill(
                        if (style.visible) "Showing" else "Hidden", false, { vm.setCaptionStyle { it.copy(visible = !it.visible) } },
                        icon = if (style.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                    )
                } else if (making == null) {
                    Pill("Auto captions", false, { vm.openPanel(Panel.CAPTION_SETUP) }, icon = Icons.Rounded.AutoAwesome)
                }
                Pill("Type one", false, vm::typeCaption, icon = Icons.Rounded.Add)
                if (cues.isNotEmpty() && making == null) Pill("Listen again", false, { vm.openPanel(Panel.CAPTION_SETUP) }, icon = Icons.Rounded.AutoAwesome)
                Pill("Open .srt", false, { actions.openSubtitles(false) }, icon = Icons.Rounded.FolderOpen)
                // A translation made elsewhere can go under the captions that are already here.
                if (cues.isNotEmpty()) Pill("Second line from .srt", false, { actions.openSubtitles(true) }, icon = Icons.Rounded.FolderOpen)
            }
            if (cues.isEmpty()) {
                if (making == null) {
                    Text(
                        "Captions are written on this phone from the sound of your clips. Nothing is uploaded, and there is no limit on length.",
                        color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
                    )
                }
            } else {
                CueList(cues, vm)
            }
        }
    }
}

@Composable
private fun CueList(cues: List<Cue>, vm: EditorViewModel) {
    val playhead by vm.playheadUs.collectAsState()
    // Which caption the playhead is in changes a few times a second at most; the list only
    // needs to hear about that, not about every frame.
    val current by remember(cues) {
        derivedStateOf { cues.indexOfLast { it.startUs <= playhead }.let { i -> if (i >= 0 && playhead < cues[i].endUs) i else -1 } }
    }
    val list = rememberLazyListState()
    LaunchedEffect(current) { if (current >= 0) list.animateScrollToItem(maxOf(0, current - 1)) }
    LazyColumn(state = list, modifier = Modifier.fillMaxWidth().heightIn(max = 148.dp)) {
        itemsIndexed(cues, key = { _, cue -> cue.startUs }) { index, cue ->
            val here = index == current
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClickLabel = "Edit caption") { vm.editCue(cue) }
                    .background(if (here) Palette.SurfaceHigh else Palette.Surface)
                    .semantics { selected = here }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(formatTime(cue.startUs), color = if (here) Palette.Accent else Palette.TextFaint, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(48.dp))
                Column(Modifier.weight(1f)) {
                    Text(cue.text, color = Palette.Text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (cue.second.isNotBlank()) Text(cue.second, color = Palette.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Choosing a language pack and a language

@Composable
internal fun CaptionSetupPanel(project: Project, vm: EditorViewModel) {
    val installed by vm.installedPacks.collectAsState()
    val download by vm.download.collectAsState()
    // The language comes first: which packs are worth offering depends on it. Empty means the
    // person isn't sure, and only packs that can work it out are offered.
    var language by rememberSaveable { mutableStateOf(vm.lastSpeechLanguage ?: "en") }
    val packs = remember(language) { SpeechCatalogue.packsFor(language) }
    var packId by rememberSaveable(language) {
        mutableStateOf(
            vm.lastSpeechPack.takeIf { last -> last in installed && packs.any { it.id == last } }
                ?: packs.firstOrNull { it.id in installed }?.id
                ?: packs.firstOrNull()?.id.orEmpty(),
        )
    }
    val pack = packs.firstOrNull { it.id == packId } ?: packs.firstOrNull()
    val sources = remember(project.clips, project.audio) { project.spokenSources() }
    val ready = pack != null && pack.id in installed

    PanelFrame("Auto captions", onDone = { vm.openPanel(Panel.CAPTIONS) }) {
        Column(
            Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()).padding(bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Spoken language", color = Palette.TextDim, fontSize = 12.sp, modifier = Modifier.padding(RowPadding))
            PillRow {
                Pill("Not sure", language.isEmpty(), { language = "" })
                SpeechCatalogue.languages.forEach { code -> Pill(Languages.name(code), language == code, { language = code }) }
            }
            val total = sources.sumOf { it.endUs - it.startUs }
            Row(Modifier.fillMaxWidth().padding(RowPadding), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    when {
                        sources.isEmpty() -> "Nothing in this project has sound to caption."
                        !ready -> "Download a pack below, once, and captions work with no connection after that."
                        sources.size == 1 -> "${formatTime(total, tenths = false)} of sound to listen to."
                        else -> "${formatTime(total, tenths = false)} of sound in ${sources.size} files to listen to."
                    },
                    color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.weight(1f),
                )
                val can = ready && sources.isNotEmpty()
                Text(
                    "Make captions",
                    color = if (can) Palette.OnAccent else Palette.TextFaint, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (can) Palette.Accent else Palette.SurfaceHigh)
                        .clickable(enabled = can, role = Role.Button) { pack?.let { vm.makeCaptions(it, language) } }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
            Text(
                if (language.isEmpty()) "Packs that can tell the language for themselves" else "Packs that hear ${Languages.name(language)}",
                color = Palette.TextDim, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
            )
            packs.forEach { each ->
                PackRow(
                    pack = each,
                    language = language,
                    chosen = each.id == pack?.id,
                    installed = each.id in installed,
                    download = (download as? DownloadState.Running)?.takeIf { it.packId == each.id },
                    onChoose = { packId = each.id },
                    onDownload = { packId = each.id; vm.downloadPack(each) },
                    onCancel = vm::cancelDownload,
                )
            }
            Text(
                buildString {
                    append("Packs come from huggingface.co. ")
                    if (vm.onMeteredConnection()) append("You are on mobile data right now. ")
                    append("Your video and sound never leave the phone.")
                },
                color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
            )
        }
    }
}

/** What a pack's test result means, in words. Empty if it was not measured in [language]. */
internal fun scoreLine(pack: SpeechPack, language: String): String {
    val score = pack.scores[language] ?: return if (language.isEmpty() || language !in SpeechCatalogue.measured) "" else "Not measured in ${Languages.name(language)}"
    return "On test recordings: ${score.words.roundToInt()} words in 100 wrong, ${score.letters.roundToInt()} letters in 100"
}

@Composable
internal fun PackRow(
    pack: SpeechPack,
    language: String,
    chosen: Boolean,
    installed: Boolean,
    download: DownloadState.Running?,
    onChoose: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(RowPadding)
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.SurfaceHigh)
            .border(1.5.dp, if (chosen) Palette.Text else Palette.SurfaceHigh, RoundedCornerShape(14.dp))
            .clickable(role = Role.RadioButton, onClick = onChoose)
            .semantics { selected = chosen }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(pack.title, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("${megabytes(pack.bytes)} · ${pack.licence} licence", color = Palette.TextDim, fontSize = 12.sp)
            }
            when {
                installed -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(16.dp))
                    Text("On this phone", color = Palette.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                download != null -> TextAction("Cancel", onCancel)
                else -> Pill("Download", false, onDownload, icon = Icons.Rounded.Download, modifier = Modifier.border(1.dp, Palette.Line, CircleShape))
            }
        }
        val score = scoreLine(pack, language)
        if (score.isNotEmpty()) Text(score, color = Palette.TextDim, fontSize = 12.sp)
        if (download != null) {
            LinearProgressIndicator(
                progress = { download.fraction }, color = Palette.Accent, trackColor = Palette.Line,
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
            )
            Text("Downloading · ${megabytes(download.doneBytes)} of ${megabytes(download.totalBytes)}", color = Palette.TextDim, fontSize = 12.sp)
        } else if (chosen) {
            Text(pack.detail, color = Palette.TextFaint, fontSize = 12.sp)
            if (pack.heavy) Text("Needs a lot of memory. On a phone with less than 8 GB the app may close while it works.", color = Palette.Danger, fontSize = 12.sp)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// One caption

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CaptionEditPanel(project: Project, vm: EditorViewModel) {
    val source by vm.editingCue.collectAsState()
    val cues = rememberCues(project)
    val cue = source?.let { s -> cues.firstOrNull { it.source == s } }
    val free = (source as? CueSource.Free)?.let { s -> project.freeCaptions.firstOrNull { it.id == s.id } }
    val focus = remember { FocusRequester() }
    val keyboardUp = WindowInsets.isImeVisible
    val field = remember(source) { TextFieldState(cue?.text ?: free?.text ?: "") }
    val under = remember(source) { TextFieldState(cue?.second ?: free?.second ?: "") }
    LaunchedEffect(source) { if (source == null) focus.requestFocus() }

    PanelFrame(
        if (source == null) "New caption" else "Caption",
        onDone = { vm.commitCaption(field.text.toString(), under.text.toString()) },
        actions = { if (source != null) TextAction("Delete", vm::deleteEditedCaption, color = Palette.Danger) },
    ) {
        Column(
            Modifier.heightIn(max = if (keyboardUp) 190.dp else 300.dp).verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicTextField(
                state = field,
                textStyle = TextStyle(color = Palette.Text, fontSize = 17.sp),
                cursorBrush = SolidColor(Palette.Accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(RowPadding)
                    .background(Palette.SurfaceHigh, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .focusRequester(focus),
                decorator = TextFieldDecorator { inner ->
                    Box {
                        if (field.text.isEmpty()) Text("What should it say?", color = Palette.TextFaint, fontSize = 17.sp)
                        inner()
                    }
                },
            )
            BasicTextField(
                state = under,
                textStyle = TextStyle(color = Palette.TextDim, fontSize = 15.sp),
                cursorBrush = SolidColor(Palette.Accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 2),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(RowPadding)
                    .background(Palette.SurfaceHigh, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                decorator = TextFieldDecorator { inner ->
                    Box {
                        if (under.text.isEmpty()) Text("Second line, such as a translation (optional)", color = Palette.TextFaint, fontSize = 15.sp)
                        inner()
                    }
                },
            )
            when {
                // A caption of its own can be moved and stretched; one that belongs to speech
                // stays with the words it was heard as.
                free != null -> {
                    val longest = (project.durationUs - free.startUs).coerceAtLeast(FreeCaption.MIN_DURATION_US)
                    LabeledSlider(
                        "Starts", formatTime(free.startUs), free.startUs / 1_000_000f, 0f..(project.durationUs / 1_000_000f).coerceAtLeast(0.1f),
                        onChange = { v ->
                            val start = (v * 1_000_000).toLong()
                            vm.placeFreeCaption(free.id, start, start + (free.endUs - free.startUs))
                            vm.seekTo(start + 20_000)
                        },
                        modifier = Modifier.padding(RowPadding),
                    )
                    LabeledSlider(
                        "Lasts", seconds(free.endUs - free.startUs), (free.endUs - free.startUs) / 1_000_000f,
                        (FreeCaption.MIN_DURATION_US / 1_000_000f)..(minOf(longest, 15_000_000L) / 1_000_000f).coerceAtLeast(0.4f),
                        onChange = { v -> vm.placeFreeCaption(free.id, free.startUs, free.startUs + (v * 1_000_000).toLong()) },
                        modifier = Modifier.padding(RowPadding),
                    )
                }
                source == null -> Text(
                    "It will start where the playhead is and stay for two seconds. Open it again to move it.",
                    color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
                )
                else -> Text(
                    "Fix what was misheard. The timing stays with the speech, so it follows the clip wherever you move or trim it.",
                    color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// How captions look

@Composable
internal fun CaptionStylePanel(project: Project, vm: EditorViewModel) {
    val style = project.captionStyle
    PanelFrame("Caption style", onDone = { vm.openPanel(Panel.CAPTIONS) }) {
        Column(
            Modifier.heightIn(max = 330.dp).verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PillRow { FontChoice.entries.forEach { f -> Pill(f.label, style.font == f, { vm.setCaptionStyle { it.copy(font = f) } }) } }
            PillRow { TextLook.entries.forEach { l -> Pill(l.label, style.look == l, { vm.setCaptionStyle { it.copy(look = l) } }) } }
            SwatchRow("Colour", TextColors, style.color) { c -> vm.setCaptionStyle { it.copy(color = c) } }
            if (style.look == TextLook.OUTLINE || style.look == TextLook.BOX || style.look == TextLook.HIGHLIGHT) {
                SwatchRow(if (style.look == TextLook.OUTLINE) "Outline" else "Fill", TextColors, style.accent) { c -> vm.setCaptionStyle { it.copy(accent = c) } }
            }
            Row(Modifier.padding(RowPadding), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = RowSpacing) {
                Text("Spoken word", color = Palette.TextDim, fontSize = 13.sp, modifier = Modifier.width(84.dp))
                CaptionHighlight.entries.forEach { h -> Pill(h.label, style.highlight == h, { vm.setCaptionStyle { it.copy(highlight = h) } }) }
            }
            if (style.highlight != CaptionHighlight.NONE) {
                SwatchRow("Its colour", TextColors, style.highlightColor) { c -> vm.setCaptionStyle { it.copy(highlightColor = c) } }
            }
            LabeledSlider(
                "Words", "${style.maxWords}", style.maxWords.toFloat(), CaptionStyle.MIN_WORDS.toFloat()..CaptionStyle.MAX_WORDS.toFloat(),
                onChange = { v -> vm.setCaptionStyle("words") { it.copy(maxWords = v.roundToInt()) } },
                modifier = Modifier.padding(RowPadding),
            )
            LabeledSlider(
                "Size", percent(style.size * 10f), style.size, 0.03f..0.14f,
                onChange = { v -> vm.setCaptionStyle("size") { it.copy(size = v) } },
                modifier = Modifier.padding(RowPadding),
            )
            LabeledSlider(
                "Height", percent((style.y + 1f) / 2f), style.y, -0.9f..0.9f,
                onChange = { v -> vm.setCaptionStyle("y") { it.copy(y = v) } },
                modifier = Modifier.padding(RowPadding),
                onReset = { vm.setCaptionStyle { it.copy(y = CaptionStyle().y) } },
            )
            PillRow {
                Pill("ALL CAPS", style.allCaps, { vm.setCaptionStyle { it.copy(allCaps = !it.allCaps) } })
                if (project.hasSecondLines) Pill("Second line", style.secondLine, { vm.setCaptionStyle { it.copy(secondLine = !it.secondLine) } })
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Cutting pauses

@Composable
internal fun PausesPanel(clip: Clip, vm: EditorViewModel, onDone: () -> Unit) {
    val map by vm.speechMap.collectAsState()
    val listening by vm.listening.collectAsState()
    var minPause by rememberSaveable { mutableFloatStateOf(0.6f) }
    var pad by rememberSaveable { mutableFloatStateOf(0.12f) }
    val found = map?.takeIf { it.clipId == clip.id }
    val plan = remember(found, minPause, pad, clip.trimStartUs, clip.trimEndUs) {
        found?.let { vm.pausePlan(it, (minPause * 1_000_000).toLong(), (pad * 1_000_000).toLong()) }
    }
    // The stretches that would go are shaded on the clip while this is open.
    LaunchedEffect(plan) { vm.showPauses(clip.id, plan) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.showPauses(null, null) } }

    PanelFrame("Cut pauses", onDone) {
        Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (found == null || plan == null) {
                Row(Modifier.padding(RowPadding).height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (listening) CircularProgressIndicator(Modifier.size(16.dp), color = Palette.Text, strokeWidth = 2.dp)
                    Text(if (listening) "Listening for where the talking is…" else "Couldn't listen to this clip.", color = Palette.Text, fontSize = 13.sp)
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(RowPadding), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        when {
                            found.speech.isEmpty() -> "No speech was found in this clip."
                            plan.pauses == 0 -> "No pauses that long."
                            else -> "${plan.pauses} ${if (plan.pauses == 1) "pause" else "pauses"} · ${formatTime(plan.removedUs)} shorter"
                        },
                        color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                    )
                    Pill(
                        "Cut them", false, { vm.cutPauses(found, (minPause * 1_000_000).toLong(), (pad * 1_000_000).toLong()) },
                        icon = Icons.Rounded.ContentCut,
                        modifier = if (plan.pauses > 0) Modifier.border(1.5.dp, Palette.Accent, CircleShape) else Modifier,
                    )
                }
                LabeledSlider(
                    "Longer than", "${(minPause * 10).roundToInt() / 10f}s", minPause, 0.2f..2f,
                    onChange = { minPause = it }, modifier = Modifier.padding(RowPadding), onReset = { minPause = 0.6f },
                )
                LabeledSlider(
                    "Leave", "${(pad * 100).roundToInt() / 100f}s", pad, 0f..0.4f,
                    onChange = { pad = it }, modifier = Modifier.padding(RowPadding), onReset = { pad = 0.12f },
                )
                Text(
                    "Shaded parts of the clip will go. \"Leave\" keeps a little quiet around each phrase so words aren't clipped.",
                    color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
                )
            }
        }
    }
    Spacer(Modifier.height(0.dp))
}
