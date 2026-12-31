package com.cuts.editor.ui.editor

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cuts.editor.cuts
import com.cuts.editor.engine.ColorGrade
import com.cuts.editor.engine.audio.BeatFinder
import com.cuts.editor.engine.export.Guide
import com.cuts.editor.model.Adjust
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.AudioClip
import com.cuts.editor.model.Clip
import com.cuts.editor.model.Filter
import com.cuts.editor.model.FitMode
import com.cuts.editor.model.FontChoice
import com.cuts.editor.model.Motion
import com.cuts.editor.model.Overlay
import com.cuts.editor.model.OverlayAnim
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.OverlayLoop
import com.cuts.editor.model.Project
import com.cuts.editor.model.SavedTextStyle
import com.cuts.editor.model.TextAlign
import com.cuts.editor.model.TextLook
import com.cuts.editor.model.TextReveal
import com.cuts.editor.model.Transform
import com.cuts.editor.model.Transition
import com.cuts.editor.model.clip
import com.cuts.editor.model.clipStartUs
import com.cuts.editor.model.formatTime
import com.cuts.editor.model.indexOfClip
import com.cuts.editor.model.keyTimeAt
import com.cuts.editor.model.poseAt
import com.cuts.editor.model.textStyle
import com.cuts.editor.ui.common.LabeledSlider
import com.cuts.editor.ui.common.PanelFrame
import com.cuts.editor.ui.common.Pill
import com.cuts.editor.ui.common.Swatch
import com.cuts.editor.ui.common.TextAction
import com.cuts.editor.ui.theme.Palette
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Things a panel can ask the screen to do because they need an Activity (pickers, permissions). */
class PanelActions(
    val pickMusic: () -> Unit,
    val pickVideoSound: () -> Unit,
    val recordVoice: () -> Unit,
    /** Opens a subtitle file: as captions, or (true) as the second line of the captions already there. */
    val openSubtitles: (asSecondLine: Boolean) -> Unit = {},
    val saveSubtitles: (suggestedName: String) -> Unit = {},
)

internal val RowPadding = PaddingValues(horizontal = 16.dp)
internal val RowSpacing = Arrangement.spacedBy(8.dp)

/** Shows the tool panel that is currently open, bound to whatever is selected. */
@Composable
fun PanelHost(panel: Panel, project: Project, selection: Selection, vm: EditorViewModel, actions: PanelActions) {
    val clip = (selection as? Selection.OfClip)?.let { project.clip(it.id) }
    val overlay = (selection as? Selection.OfOverlay)?.let { s -> project.overlays.firstOrNull { it.id == s.id } }
    val audio = (selection as? Selection.OfAudio)?.let { s -> project.audio.firstOrNull { it.id == s.id } }
    val done = { vm.closePanel() }

    when (panel) {
        Panel.NONE -> Unit
        Panel.SPEED -> clip?.let { SpeedPanel(it, vm, done) }
        Panel.VOLUME -> clip?.let { VolumePanel(project, selection, it, vm, done) }
        Panel.FILTER -> clip?.let { FilterPanel(it, vm, done) }
        Panel.ADJUST -> clip?.let { AdjustPanel(it, vm, done) }
        Panel.TRANSFORM -> clip?.let { TransformPanel(project, it, vm, done) }
        Panel.MOTION -> clip?.let { MotionPanel(it, vm, done) }
        Panel.TRANSITION -> TransitionPanel(project, vm, done)
        Panel.CANVAS -> CanvasPanel(project, vm, done)
        Panel.TEXT -> overlay?.let { TextPanel(it, vm) }
        Panel.LAYER -> overlay?.let { LayerPanel(it, vm, done) }
        Panel.STICKER -> StickerPanel(vm, done)
        Panel.AUDIO -> AudioSourcePanel(actions, done)
        Panel.VOICE -> VoicePanel(vm, done)
        Panel.AUDIO_LEVEL -> audio?.let { AudioLevelPanel(project, selection, it, vm, done) }
        Panel.BEATS -> audio?.let { BeatsPanel(it, vm, done) }
        Panel.REORDER -> ReorderPanel(project, selection, vm, done)
        Panel.CAPTIONS -> CaptionsPanel(project, vm, actions, done)
        Panel.CAPTION_SETUP -> CaptionSetupPanel(project, vm)
        Panel.CAPTION_EDIT -> CaptionEditPanel(project, vm)
        Panel.CAPTION_STYLE -> CaptionStylePanel(project, vm)
        Panel.PAUSES -> clip?.let { PausesPanel(it, vm, done) }
        Panel.KEYFRAMES -> KeyframePanel(project, selection, vm, done)
        Panel.PUNCH -> clip?.let { PunchPanel(project, it, vm, done) }
    }
}

internal fun percent(value: Float): String = "${(value * 100).roundToInt()}"

internal fun seconds(us: Long): String = "${(us / 100_000) / 10f}s"

@Composable
internal fun PillRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(RowPadding),
        horizontalArrangement = RowSpacing,
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

// ---------------------------------------------------------------------------------------------

@Composable
private fun VolumePanel(project: Project, selection: Selection, clip: Clip, vm: EditorViewModel, onDone: () -> Unit) {
    PanelFrame("Volume", onDone) {
        Column(Modifier.padding(RowPadding).padding(bottom = 12.dp)) {
            if (!clip.hasAudio) {
                Text("This clip has no sound.", color = Palette.TextDim, fontSize = 13.sp, modifier = Modifier.padding(vertical = 12.dp))
                return@Column
            }
            // Points the trim has hidden are not counted: they are not on the timeline to be seen.
            VolumeOverTime(project, selection, vm, muted = clip.muted, pointCount = clip.volumeKeys.count { it.atUs in clip.trimStartUs..clip.trimEndUs })
            val maxFade = min(3_000_000L, clip.durationUs / 2).coerceAtLeast(1)
            LabeledSlider(
                "Fade in", seconds(clip.audioFadeInUs), clip.audioFadeInUs.toFloat(), 0f..maxFade.toFloat(),
                onChange = { v -> vm.updateSelectedClip("fade-in") { it.copy(audioFadeInUs = v.toLong()) } },
            )
            LabeledSlider(
                "Fade out", seconds(clip.audioFadeOutUs), clip.audioFadeOutUs.toFloat(), 0f..maxFade.toFloat(),
                onChange = { v -> vm.updateSelectedClip("fade-out") { it.copy(audioFadeOutUs = v.toLong()) } },
            )
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = RowSpacing) {
                Pill(if (clip.muted) "Unmute" else "Mute", clip.muted, { vm.updateSelectedClip { it.copy(muted = !it.muted) } })
            }
        }
    }
}

@Composable
private fun FilterPanel(clip: Clip, vm: EditorViewModel, onDone: () -> Unit) {
    val thumbnails = LocalContext.current.cuts.thumbnails
    val sampleTimeUs = clip.trimStartUs + (clip.trimEndUs - clip.trimStartUs) / 2
    // One real frame from the clip, tinted per filter: an honest preview instead of a stock photo.
    val sample by produceState<ImageBitmap?>(null, clip.uri, sampleTimeUs / 500_000) {
        value = thumbnails.frame(clip.uri, clip.kind, if (clip.isImage) 0 else sampleTimeUs, heightPx = 200)?.asImageBitmap()
    }
    PanelFrame("Filters", onDone, actions = { TextAction("Apply to all", { vm.applyLookToAll() }) }) {
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LazyRow(contentPadding = RowPadding, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(Filter.entries) { filter ->
                    val selected = clip.filter == filter
                    Column(
                        modifier = Modifier.width(64.dp).clickable(role = Role.Button) { vm.setFilter(filter) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Palette.SurfaceHigh)
                                .border(2.dp, if (selected) Palette.Accent else Color.Transparent, RoundedCornerShape(10.dp)),
                        ) {
                            sample?.let {
                                val matrix = remember(filter) { ColorMatrix(ColorGrade.forFilter(filter).toColorMatrixValues()) }
                                Image(
                                    it, contentDescription = null, contentScale = ContentScale.Crop,
                                    colorFilter = ColorFilter.colorMatrix(matrix),
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Text(
                            filter.label,
                            color = if (selected) Palette.Text else Palette.TextDim,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (clip.filter != Filter.NONE) {
                LabeledSlider(
                    "Strength", percent(clip.filterStrength), clip.filterStrength, 0f..1f,
                    onChange = { vm.setFilterStrength(it) },
                    modifier = Modifier.padding(RowPadding),
                )
            }
        }
    }
}

private enum class AdjustKnob(val label: String, val from: Float, val get: (Adjust) -> Float, val set: (Adjust, Float) -> Adjust) {
    BRIGHTNESS("Brightness", -1f, { it.brightness }, { a, v -> a.copy(brightness = v) }),
    CONTRAST("Contrast", -1f, { it.contrast }, { a, v -> a.copy(contrast = v) }),
    SATURATION("Saturation", -1f, { it.saturation }, { a, v -> a.copy(saturation = v) }),
    WARMTH("Warmth", -1f, { it.warmth }, { a, v -> a.copy(warmth = v) }),
    TINT("Tint", -1f, { it.tint }, { a, v -> a.copy(tint = v) }),
    FADE("Fade", 0f, { it.fade }, { a, v -> a.copy(fade = v) }),
}

@Composable
private fun AdjustPanel(clip: Clip, vm: EditorViewModel, onDone: () -> Unit) {
    // One slider, many knobs: keeps the panel short enough that the picture stays big.
    var knob by rememberSaveable { mutableStateOf(AdjustKnob.BRIGHTNESS) }
    PanelFrame(
        "Adjust", onDone,
        actions = {
            if (!clip.adjust.isNeutral) TextAction("Reset", { vm.updateSelectedClip { it.copy(adjust = Adjust()) } })
            TextAction("Apply to all", { vm.applyLookToAll() })
        },
    ) {
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PillRow {
                AdjustKnob.entries.forEach { k ->
                    val changed = k.get(clip.adjust) != 0f
                    Pill(if (changed) "${k.label} •" else k.label, knob == k, { knob = k })
                }
            }
            val value = knob.get(clip.adjust)
            LabeledSlider(
                knob.label, percent(value), value, knob.from..1f,
                onChange = { v ->
                    // Snap to zero near the middle so "unchanged" is easy to find again.
                    val snapped = if (kotlin.math.abs(v) < 0.03f) 0f else v
                    vm.setAdjust(knob.name) { knob.set(it, snapped) }
                },
                onReset = { vm.setAdjust(knob.name) { knob.set(it, 0f) } },
                modifier = Modifier.padding(RowPadding),
            )
        }
    }
}

@Composable
private fun TransformPanel(project: Project, clip: Clip, vm: EditorViewModel, onDone: () -> Unit) {
    val t = clip.transform
    val playhead by vm.playheadUs.collectAsState()
    // What the sliders show is the clip as it is at the playhead, keyframes and all.
    val pose = remember(clip, playhead, project.clips) {
        val index = project.indexOfClip(clip.id)
        clip.poseAt(clip.keyTimeAt((playhead - project.clipStartUs(index)).coerceIn(0, clip.durationUs)))
    }
    PanelFrame("Position", onDone, actions = { TextAction("Reset", { vm.pose("reset") { it.copy(x = 0f, y = 0f, scale = 1f, rotation = 0f) } }) }) {
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PillRow {
                Pill("Fit", t.mode == FitMode.FIT, { vm.setTransform("mode") { it.copy(mode = FitMode.FIT) } })
                Pill("Fill", t.mode == FitMode.FILL, { vm.setTransform("mode") { it.copy(mode = FitMode.FILL) } })
                Pill("Rotate", false, { vm.pose("rotate") { it.copy(rotation = ((it.rotation - 90f) % 360f)) } }, icon = Icons.AutoMirrored.Rounded.RotateRight)
                Pill("Mirror", t.flipH, { vm.setTransform("flip") { it.copy(flipH = !it.flipH) } }, icon = Icons.Rounded.Flip)
                Pill("Flip", t.flipV, { vm.setTransform("flipv") { it.copy(flipV = !it.flipV) } })
            }
            LabeledSlider(
                "Zoom", "${percent(pose.scale)}%", ln(pose.scale) / ln(2f), -2f..2f,
                onChange = { v -> vm.pose("zoom") { it.copy(scale = 2f.pow(v)) } },
                onReset = { vm.pose("zoom") { it.copy(scale = 1f) } },
                modifier = Modifier.padding(RowPadding),
            )
            Text(
                if (clip.keys.isEmpty()) "Drag, pinch or twist the picture to place it by hand."
                else "This clip has keyframes: what you change here is set at the playhead.",
                color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
            )
        }
    }
}

@Composable
private fun MotionPanel(clip: Clip, vm: EditorViewModel, onDone: () -> Unit) {
    PanelFrame("Motion", onDone) {
        Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PillRow { Motion.entries.forEach { m -> Pill(m.label, clip.motion == m, { vm.setMotion(m) }) } }
            Text(
                "A slow move across the whole clip. Brings photos to life.",
                color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
            )
        }
    }
}

@Composable
private fun TransitionPanel(project: Project, vm: EditorViewModel, onDone: () -> Unit) {
    val targetId by vm.transitionClip.collectAsStateWithLifecycle()
    val clip = project.clip(targetId) ?: return
    PanelFrame("Transition", onDone, actions = { TextAction("Apply to all", { vm.applyTransitionToAll() }) }) {
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PillRow { Transition.entries.forEach { t -> Pill(t.label, clip.transitionIn == t, { vm.setTransition(t) }) } }
            if (clip.transitionIn != Transition.NONE) {
                LabeledSlider(
                    "Length", seconds(clip.transitionUs), clip.transitionUs.toFloat(), 200_000f..2_000_000f,
                    onChange = { vm.setTransitionDuration((it / 50_000f).roundToInt() * 50_000L) },
                    modifier = Modifier.padding(RowPadding),
                )
            }
        }
    }
}

private val BackgroundColors = listOf(
    0xFF000000, 0xFFFFFFFF, 0xFF1C1C1E, 0xFF8E8E93, 0xFFF2E9DC, 0xFFFF5D63, 0xFFFFB648, 0xFFD6FF3D, 0xFF41C9FF, 0xFF5B5BFF, 0xFFFF79B8,
).map { it.toInt() }

@Composable
private fun CanvasPanel(project: Project, vm: EditorViewModel, onDone: () -> Unit) {
    PanelFrame("Canvas", onDone) {
        Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LazyRow(contentPadding = RowPadding, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(AspectRatio.entries) { ratio ->
                    val selected = project.ratio == ratio
                    Column(
                        modifier = Modifier
                            .width(88.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) Palette.SurfaceHigh else Color.Transparent)
                            .clickable(role = Role.Button) { vm.setRatio(ratio) }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                            val w = if (ratio.value >= 1f) 30f else 30f * ratio.value
                            val h = if (ratio.value >= 1f) 30f / ratio.value else 30f
                            Box(Modifier.size(w.dp, h.dp).border(2.dp, if (selected) Palette.Accent else Palette.TextDim, RoundedCornerShape(4.dp)))
                        }
                        Text(ratio.label, color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(ratio.hint, color = Palette.TextFaint, fontSize = 10.sp, maxLines = 1)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(RowPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Background", color = Palette.TextDim, fontSize = 13.sp)
                Pill("Blur", project.background.blur, { vm.setBackgroundBlur(!project.background.blur) }, icon = Icons.Rounded.BlurOn)
                BackgroundColors.forEach { c ->
                    Swatch(Color(c), !project.background.blur && project.background.color == c, { vm.setBackgroundColor(c) })
                }
            }
            // Only full-screen vertical video has an app's buttons drawn over it.
            if (project.ratio == AspectRatio.R9_16) {
                val guideName by vm.guide.collectAsState()
                val current = Guide.entries.firstOrNull { it.name == guideName } ?: Guide.NONE
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(RowPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Safe area", color = Palette.TextDim, fontSize = 13.sp)
                    Guide.entries.forEach { guide -> Pill(guide.label, current == guide, { vm.setGuide(guide) }) }
                }
                if (current != Guide.NONE) {
                    Text(
                        "${current.note}. Keep faces and text inside the dashed box.",
                        color = Palette.TextFaint, fontSize = 11.sp, modifier = Modifier.padding(RowPadding),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Text

internal val TextColors = listOf(
    0xFFFFFFFF, 0xFF000000, 0xFFD6FF3D, 0xFFFFE04A, 0xFFFFB648, 0xFFFF5D63, 0xFFFF79B8, 0xFFA594FF, 0xFF41C9FF, 0xFF5FE3A4,
).map { it.toInt() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextPanel(overlay: Overlay, vm: EditorViewModel) {
    val spec = overlay.content as? OverlayContent.Text ?: return
    val focus = remember { FocusRequester() }
    val keyboardUp = WindowInsets.isImeVisible
    // The field owns its text while it is open; the project follows it. That way typing never
    // waits on a round trip through the project and back.
    val field = remember(overlay.id) { TextFieldState(spec.text) }
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collect { typed -> vm.updateSelectedText("typing") { it.copy(text = typed) } }
    }
    LaunchedEffect(overlay.id) { if (spec.text.isEmpty()) focus.requestFocus() }
    DisposableEffect(overlay.id) { onDispose { vm.discardEmptyText() } }

    PanelFrame("Text", onDone = { vm.closePanel() }) {
        Column(
            Modifier.heightIn(max = if (keyboardUp) 210.dp else 330.dp).verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicTextField(
                state = field,
                textStyle = TextStyle(color = Palette.Text, fontSize = 17.sp),
                cursorBrush = SolidColor(Palette.Accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(RowPadding)
                    .background(Palette.SurfaceHigh, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .focusRequester(focus),
                decorator = TextFieldDecorator { inner ->
                    Box {
                        if (field.text.isEmpty()) Text("Type something", color = Palette.TextFaint, fontSize = 17.sp)
                        inner()
                    }
                },
            )
            val saved by vm.savedTextStyles.collectAsState()
            PillRow {
                Pill("Save style", false, vm::saveTextStyle, icon = Icons.Rounded.Add)
                saved.forEach { style -> SavedStyleChip(style, style == overlay.textStyle(), { vm.applyTextStyle(style) }, { vm.forgetTextStyle(style) }) }
            }
            PillRow { FontChoice.entries.forEach { f -> Pill(f.label, spec.font == f, { vm.updateSelectedText { it.copy(font = f) } }) } }
            PillRow { TextLook.entries.forEach { l -> Pill(l.label, spec.style == l, { vm.updateSelectedText { it.copy(style = l) } }) } }
            PillRow {
                TextReveal.entries.forEach { r ->
                    Pill(r.label, spec.reveal == r, {
                        vm.updateSelectedText { it.copy(reveal = r) }
                        // Show it happen.
                        if (r != TextReveal.ALL) { vm.seekTo(overlay.startUs); vm.engine.play() }
                    })
                }
            }
            SwatchRow("Colour", TextColors, spec.color) { c -> vm.updateSelectedText { it.copy(color = c) } }
            if (spec.style == TextLook.OUTLINE || spec.style == TextLook.BOX || spec.style == TextLook.HIGHLIGHT) {
                SwatchRow(if (spec.style == TextLook.OUTLINE) "Outline" else "Fill", TextColors, spec.accent) { c -> vm.updateSelectedText { it.copy(accent = c) } }
            }
            LabeledSlider(
                "Size", percent(spec.size * 10f), spec.size, 0.03f..0.22f,
                onChange = { v -> vm.updateSelectedText("text-size") { it.copy(size = v) } },
                modifier = Modifier.padding(RowPadding),
            )
            Row(Modifier.padding(RowPadding), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = RowSpacing) {
                AlignButton(Icons.AutoMirrored.Rounded.FormatAlignLeft, spec.align == TextAlign.LEFT) { vm.updateSelectedText { it.copy(align = TextAlign.LEFT) } }
                AlignButton(Icons.Rounded.FormatAlignCenter, spec.align == TextAlign.CENTER) { vm.updateSelectedText { it.copy(align = TextAlign.CENTER) } }
                AlignButton(Icons.AutoMirrored.Rounded.FormatAlignRight, spec.align == TextAlign.RIGHT) { vm.updateSelectedText { it.copy(align = TextAlign.RIGHT) } }
                Spacer(Modifier.width(4.dp))
                Pill("ALL CAPS", spec.allCaps, { vm.updateSelectedText { it.copy(allCaps = !it.allCaps) } })
            }
        }
    }
}

/** A kept text look, shown as a sample in its own colours. Tap to use it, hold to remove it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedStyleChip(style: SavedTextStyle, selected: Boolean, onUse: () -> Unit, onForget: () -> Unit) {
    val boxed = style.style == TextLook.BOX || style.style == TextLook.HIGHLIGHT
    // A sample that can't be read helps nobody: white on white gets a dark ground instead.
    val ground = if (boxed) Color(style.accent) else if (ColorUtils.calculateLuminance(style.color) > 0.25) Palette.SurfaceHigh else Palette.Text
    Row(
        Modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(ground)
            .border(if (selected) 2.dp else 1.dp, if (selected) Palette.Accent else Palette.Line, CircleShape)
            .combinedClickable(role = Role.Button, onClickLabel = "Use this style", onLongClickLabel = "Remove this style", onLongClick = onForget, onClick = onUse)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (style.allCaps) "AA · ${style.font.label.uppercase()}" else "Aa · ${style.font.label}",
            color = Color(style.color), fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        )
    }
}

@Composable
internal fun SwatchRow(label: String, colors: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(RowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, color = Palette.TextDim, fontSize = 13.sp, modifier = Modifier.width(58.dp))
        colors.forEach { c -> Swatch(Color(c), selected == c, { onPick(c) }, size = 30.dp) }
    }
}

@Composable
private fun AlignButton(icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (selected) Palette.Text else Palette.SurfaceHigh)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) Palette.Ink else Palette.Text, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun LayerPanel(overlay: Overlay, vm: EditorViewModel, onDone: () -> Unit) {
    PanelFrame("Animate", onDone) {
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("In", color = Palette.TextDim, fontSize = 12.sp, modifier = Modifier.padding(RowPadding))
            PillRow { OverlayAnim.entries.forEach { a -> Pill(a.label, overlay.animIn == a, { vm.updateSelectedOverlay { it.copy(animIn = a) }; vm.seekTo(overlay.startUs); vm.engine.play() }) } }
            Text("Out", color = Palette.TextDim, fontSize = 12.sp, modifier = Modifier.padding(RowPadding))
            PillRow { OverlayAnim.entries.forEach { a -> Pill(a.label, overlay.animOut == a, { vm.updateSelectedOverlay { it.copy(animOut = a) } }) } }
            Text("While showing", color = Palette.TextDim, fontSize = 12.sp, modifier = Modifier.padding(RowPadding))
            PillRow { OverlayLoop.entries.forEach { l -> Pill(l.label, overlay.loop == l, { vm.updateSelectedOverlay { it.copy(loop = l) }; if (l != OverlayLoop.NONE) vm.engine.play() }) } }
            if (overlay.keys.isEmpty()) {
                LabeledSlider(
                    "Opacity", "${percent(overlay.opacity)}%", overlay.opacity, 0.05f..1f,
                    onChange = { v -> vm.pose("opacity") { it.copy(opacity = v) } },
                    modifier = Modifier.padding(RowPadding),
                )
            } else {
                Text(
                    "This layer has keyframes. Its opacity is set there, a keyframe at a time.",
                    color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
                )
            }
        }
    }
}

private val Stickers = (
    "😀 😂 🥹 😍 🤩 😎 🥳 😭 😡 🤯 🥶 😴 🤔 🫡 🙌 👏 👍 👎 🙏 💪 👀 🫶 ❤️ 🧡 💛 💚 💙 💜 🖤 🤍 💔 💯 " +
        "🔥 ✨ ⭐ 🌟 💫 ⚡ 💥 🎉 🎊 🎈 🎁 🏆 🥇 👑 💎 💰 📈 📌 📍 ✅ ❌ ⚠️ ❓ ❗ ➡️ ⬅️ ⬆️ ⬇️ 👉 👈 👆 👇 " +
        "🎬 🎥 📸 🎵 🎶 🎤 🎧 📱 💻 ⏰ 📅 ✈️ 🚗 🏠 🌍 🌈 ☀️ 🌙 ☁️ ❄️ 🌊 🌸 🌹 🍕 🍔 ☕ 🍰 🍿 ⚽ 🏀 🐶 🐱"
    ).split(' ').filter { it.isNotBlank() }

@Composable
private fun StickerPanel(vm: EditorViewModel, onDone: () -> Unit) {
    PanelFrame("Stickers", onDone) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(46.dp),
            modifier = Modifier.fillMaxWidth().height(196.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) {
            items(Stickers) { emoji ->
                Box(
                    Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { vm.addEmoji(emoji) },
                    contentAlignment = Alignment.Center,
                ) { Text(emoji, fontSize = 26.sp) }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Audio

@Composable
private fun AudioSourcePanel(actions: PanelActions, onDone: () -> Unit) {
    PanelFrame("Add audio", onDone) {
        Row(Modifier.fillMaxWidth().padding(RowPadding).padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SourceCard(Icons.Rounded.MusicNote, "Music", "From your phone", Palette.LaneMusic, actions.pickMusic, Modifier.weight(1f))
            SourceCard(Icons.Rounded.Mic, "Voice-over", "Record now", Palette.LaneVoice, actions.recordVoice, Modifier.weight(1f))
            SourceCard(Icons.Rounded.Videocam, "From video", "Use its sound", Palette.LaneImage, actions.pickVideoSound, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SourceCard(icon: ImageVector, title: String, subtitle: String, tint: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.SurfaceHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Text(title, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(subtitle, color = Palette.TextDim, fontSize = 11.sp)
    }
}

@Composable
private fun VoicePanel(vm: EditorViewModel, onDone: () -> Unit) {
    val recording by vm.recording.collectAsStateWithLifecycle()
    var elapsedMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(recording) {
        if (recording) {
            val start = System.currentTimeMillis()
            while (true) {
                elapsedMs = System.currentTimeMillis() - start
                delay(100)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { vm.stopRecording() } }
    PanelFrame("Voice-over", onDone) {
        Row(
            Modifier.fillMaxWidth().padding(RowPadding).padding(bottom = 18.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                Modifier
                    .size(60.dp)
                    .clip(CircleShape)
                    .background(if (recording) Palette.SurfaceHigh else Palette.Danger)
                    .clickable(role = Role.Button) { if (recording) vm.stopRecording() else vm.startRecording() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (recording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                    contentDescription = if (recording) "Stop" else "Record",
                    tint = if (recording) Palette.Danger else Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (recording) "Recording  ${formatTime(elapsedMs * 1000)}" else "Tap to record",
                    color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (recording) "The video plays so you can talk over it." else "Recording starts at the playhead. Headphones stop the video's sound leaking in.",
                    color = Palette.TextDim, fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun AudioLevelPanel(project: Project, selection: Selection, audio: AudioClip, vm: EditorViewModel, onDone: () -> Unit) {
    PanelFrame("Volume", onDone) {
        Column(Modifier.padding(RowPadding).padding(bottom = 12.dp)) {
            VolumeOverTime(project, selection, vm, muted = false, pointCount = audio.volumeKeys.count { it.atUs in audio.trimStartUs..audio.trimEndUs })
            val maxFade = min(5_000_000L, audio.durationUs / 2).coerceAtLeast(1)
            LabeledSlider(
                "Fade in", seconds(audio.fadeInUs), audio.fadeInUs.toFloat(), 0f..maxFade.toFloat(),
                onChange = { v -> vm.updateSelectedAudio("fade-in") { it.copy(fadeInUs = v.toLong()) } },
            )
            LabeledSlider(
                "Fade out", seconds(audio.fadeOutUs), audio.fadeOutUs.toFloat(), 0f..maxFade.toFloat(),
                onChange = { v -> vm.updateSelectedAudio("fade-out") { it.copy(fadeOutUs = v.toLong()) } },
            )
        }
    }
}


// ---------------------------------------------------------------------------------------------
// Beats

@Composable
private fun BeatsPanel(audio: AudioClip, vm: EditorViewModel, onDone: () -> Unit) {
    val finding by vm.findingBeats.collectAsState()
    val count = audio.beats.count { it in audio.trimStartUs..audio.trimEndUs }
    PanelFrame("Beats", onDone, actions = {
        if (audio.beats.isNotEmpty()) {
            TextAction("Clear", vm::clearBeats)
            // Stepping from beat to beat puts the playhead exactly on one, ready for a split.
            HeaderIcon(Icons.Rounded.SkipPrevious, "Previous beat") { vm.jumpToBeat(forward = false) }
            HeaderIcon(Icons.Rounded.SkipNext, "Next beat") { vm.jumpToBeat(forward = true) }
        }
    }) {
        Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PillRow {
                if (finding) {
                    Row(
                        Modifier.height(36.dp).clip(CircleShape).background(Palette.SurfaceHigh).padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(14.dp), color = Palette.Text, strokeWidth = 2.dp)
                        Text("Listening…", color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Pill(if (audio.beats.isEmpty()) "Find beats" else "Find again", false, vm::findBeats, icon = Icons.Rounded.GraphicEq)
                }
                Pill("Mark", false, vm::markBeat, icon = Icons.Rounded.Add)
                if (audio.beats.size >= 2) {
                    Pill("Fewer", false, vm::fewerBeats)
                    Pill("More", false, vm::moreBeats)
                }
            }
            Text(
                when {
                    count > 0 -> "$count beats marked · ${BeatFinder.tempo(audio.beats)} a minute. Clip ends and layers snap to them as you drag."
                    else -> "Find the beat of this sound, or play it and tap Mark in time. Cuts then snap to the beat."
                },
                color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
            )
        }
    }
}

@Composable
internal fun HeaderIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = Palette.Text, modifier = Modifier.size(22.dp))
    }
}

// ---------------------------------------------------------------------------------------------
// Reorder

private val ReorderTile = 64.dp
private val ReorderGap = 8.dp

/**
 * The clips as a row of equal tiles, whatever their length, so that a two-minute clip is as easy
 * to pick up and move as a two-second one. Hold a tile, drag it, let go.
 */
@Composable
private fun ReorderPanel(project: Project, selection: Selection, vm: EditorViewModel, onDone: () -> Unit) {
    val density = LocalDensity.current
    val slotPx = with(density) { (ReorderTile + ReorderGap).toPx() }
    val edgePx = with(density) { 56.dp.toPx() }
    val scroll = rememberScrollState()
    val haptics = LocalHapticFeedback.current
    val clips = project.clips

    var draggedId by remember { mutableStateOf<String?>(null) }
    var dragPx by remember { mutableFloatStateOf(0f) }
    var viewportPx by remember { mutableFloatStateOf(0f) }
    val from = clips.indexOfFirst { it.id == draggedId }
    val target = if (from < 0) -1 else (from + (dragPx / slotPx).roundToInt()).coerceIn(0, clips.lastIndex)

    // Bring the selected clip into view when the panel opens.
    LaunchedEffect(Unit) {
        val index = (selection as? Selection.OfClip)?.let { s -> clips.indexOfFirst { it.id == s.id } } ?: -1
        if (index > 0) scroll.scrollTo(((index - 1) * slotPx).toInt())
    }
    // Near either edge the row scrolls under the finger, and the tile keeps up with it.
    LaunchedEffect(draggedId) {
        if (draggedId == null) return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val index = clips.indexOfFirst { it.id == draggedId }
            if (index < 0) break
            val centre = index * slotPx + slotPx / 2 + dragPx - scroll.value
            val push = when {
                centre < edgePx -> -(edgePx - centre).coerceAtMost(edgePx) / edgePx
                centre > viewportPx - edgePx -> (centre - (viewportPx - edgePx)).coerceAtMost(edgePx) / edgePx
                else -> 0f
            }
            if (push != 0f) dragPx += scroll.scrollBy(push * slotPx * 0.22f)
        }
    }

    PanelFrame("Reorder", onDone) {
        Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { viewportPx = it.width.toFloat() }
                    .horizontalScroll(scroll)
                    .padding(horizontal = 16.dp),
            ) {
                clips.forEachIndexed { index, clip ->
                    key(clip.id) {
                        val dragging = clip.id == draggedId
                        // Tiles between where the dragged one came from and where it is going
                        // step aside by one place.
                        val shift = when {
                            dragging || from < 0 -> 0f
                            from < target && index in (from + 1)..target -> -slotPx
                            target < from && index in target until from -> slotPx
                            else -> 0f
                        }
                        val animatedShift by animateFloatAsState(shift, label = "shift")
                        Box(
                            Modifier
                                .padding(end = ReorderGap)
                                .zIndex(if (dragging) 1f else 0f)
                                // The gesture belongs to the tile's place in the row, not to
                                // the layer below that slides the picture about under the finger.
                                .pointerInput(clip.id) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            dragPx = 0f
                                            draggedId = clip.id
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragPx += amount.x
                                        },
                                        onDragEnd = {
                                            val now = vm.project.value?.clips.orEmpty()
                                            val start = now.indexOfFirst { it.id == clip.id }
                                            if (start >= 0) {
                                                val end = (start + (dragPx / slotPx).roundToInt()).coerceIn(0, now.lastIndex)
                                                if (end != start) {
                                                    val ids = now.map { it.id }.toMutableList()
                                                    ids.add(end, ids.removeAt(start))
                                                    vm.reorderClips(ids, clip.id)
                                                }
                                            }
                                            draggedId = null
                                            dragPx = 0f
                                        },
                                        onDragCancel = {
                                            draggedId = null
                                            dragPx = 0f
                                        },
                                    )
                                }
                                .graphicsLayer {
                                    translationX = if (dragging) dragPx else animatedShift
                                    val lift = if (dragging) 1.08f else 1f
                                    scaleX = lift
                                    scaleY = lift
                                }
                                .size(ReorderTile)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Palette.SurfaceHigh)
                                .then(if (dragging || selection == Selection.OfClip(clip.id)) Modifier.border(2.dp, Palette.Text, RoundedCornerShape(10.dp)) else Modifier)
                                .semantics {
                                    contentDescription = "Clip ${index + 1} of ${clips.size}, ${formatTime(clip.durationUs)}"
                                    // Dragging isn't possible with a screen reader; these are.
                                    customActions = listOfNotNull(
                                        if (index > 0) CustomAccessibilityAction("Move earlier") { vm.reorderClips(moved(clips, index, index - 1), clip.id); true } else null,
                                        if (index < clips.lastIndex) CustomAccessibilityAction("Move later") { vm.reorderClips(moved(clips, index, index + 1), clip.id); true } else null,
                                    )
                                },
                        ) {
                            ReorderThumb(clip)
                            Text(
                                "${index + 1}",
                                color = Palette.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(4.dp).clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                            Text(
                                formatTime(clip.durationUs),
                                color = Palette.Text, fontSize = 10.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                    .background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
            Text("Hold a clip, then drag it to its new place.", color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding))
        }
    }
}

private fun moved(clips: List<Clip>, from: Int, to: Int): List<String> =
    clips.map { it.id }.toMutableList().apply { add(to, removeAt(from)) }

@Composable
private fun ReorderThumb(clip: Clip) {
    val thumbnails = LocalContext.current.cuts.thumbnails
    val timeUs = if (clip.isImage) 0L else clip.trimStartUs
    val bitmap by produceState<ImageBitmap?>(thumbnails.cached(clip.uri, timeUs)?.asImageBitmap(), clip.uri, timeUs / 500_000L) {
        value = thumbnails.frame(clip.uri, clip.kind, timeUs)?.asImageBitmap()
    }
    bitmap?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
}
