package com.cuts.editor.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cuts.editor.model.Clip
import com.cuts.editor.model.DEFAULT_PUNCH
import com.cuts.editor.model.Ease
import com.cuts.editor.model.Keyframe
import com.cuts.editor.model.MAX_PUNCH
import com.cuts.editor.model.Pose
import com.cuts.editor.model.Project
import com.cuts.editor.model.SpeedShape
import com.cuts.editor.model.clipStartUs
import com.cuts.editor.model.formatTime
import com.cuts.editor.model.hasSpeedCurve
import com.cuts.editor.model.indexOfClip
import com.cuts.editor.model.jumpCutRuns
import com.cuts.editor.model.keyNear
import com.cuts.editor.model.keyTimeAt
import com.cuts.editor.model.localOfKey
import com.cuts.editor.model.poseAt
import com.cuts.editor.model.speedOn
import com.cuts.editor.ui.common.LabeledSlider
import com.cuts.editor.ui.common.PanelFrame
import com.cuts.editor.ui.common.Pill
import com.cuts.editor.ui.common.TextAction
import com.cuts.editor.ui.theme.Palette
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------
// Speed

@Composable
internal fun SpeedPanel(clip: Clip, vm: EditorViewModel, onDone: () -> Unit) {
    var onCurve by remember(clip.id) { mutableStateOf(clip.hasSpeedCurve) }
    PanelFrame("Speed", onDone) {
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PillRow {
                Pill("One speed", !onCurve, { onCurve = false })
                Pill("Curve", onCurve, { onCurve = true })
                Text("Length ${formatTime(clip.durationUs)}", color = Palette.TextDim, fontSize = 12.sp)
            }
            if (!onCurve) {
                PillRow {
                    listOf(0.25f, 0.5f, 1f, 1.5f, 2f, 3f, 4f).forEach { preset ->
                        Pill(
                            "${if (preset % 1f == 0f) preset.toInt().toString() else preset.toString()}×",
                            !clip.hasSpeedCurve && clip.speed == preset, { vm.setSpeed(preset) },
                        )
                    }
                }
                if (clip.hasSpeedCurve) {
                    Text(
                        "This clip follows a speed curve. Picking a speed here replaces it.",
                        color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
                    )
                } else {
                    // Speed is perceived in ratios, so the slider is logarithmic: 1× sits in the middle.
                    LabeledSlider(
                        label = "Speed",
                        valueText = "${(clip.speed * 100).roundToInt() / 100f}×",
                        value = (ln(clip.speed) / ln(2f)),
                        range = -2f..2f,
                        onChange = { vm.setSpeed(((2f.pow(it)) * 20).roundToInt() / 20f) },
                        onReset = { vm.setSpeed(1f) },
                        modifier = Modifier.padding(RowPadding),
                    )
                    Row(Modifier.padding(RowPadding), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = RowSpacing) {
                        Pill("Keep voice pitch", clip.keepPitch, { vm.updateSelectedClip { it.copy(keepPitch = !it.keepPitch) } })
                    }
                }
            } else {
                PillRow {
                    SpeedShape.entries.forEach { shape ->
                        val chosen = clip.hasSpeedCurve && clip.speedCurve.map { it.speed } == shape.points.map { it.second }
                        Pill(shape.label, chosen, { vm.setSpeedShape(shape) })
                    }
                }
                if (clip.hasSpeedCurve) {
                    SpeedGraph(clip, vm)
                    Row(Modifier.padding(RowPadding), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Drag a point up for faster, down for slower. The sound follows the speed.",
                            color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.weight(1f),
                        )
                        TextAction("Remove curve", vm::clearSpeedCurve)
                    }
                } else {
                    Text(
                        "Pick a shape to start from. A curve changes speed inside the clip: fast into a moment, slow through it, fast out.",
                        color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
                    )
                }
            }
        }
    }
}

private const val GRAPH_OCTAVES = 2f // 0.25× at the bottom, 4× at the top

/** The curve over the clip's footage, with its points to drag. Up is faster. */
@Composable
private fun SpeedGraph(clip: Clip, vm: EditorViewModel) {
    val current by rememberUpdatedState(clip)
    var held by remember { mutableIntStateOf(-1) }
    Canvas(
        Modifier
            .padding(RowPadding)
            .fillMaxWidth()
            .height(96.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Palette.SurfaceHigh)
            .semantics { contentDescription = "Speed curve" }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { start ->
                        val c = current
                        val span = (c.trimEndUs - c.trimStartUs).coerceAtLeast(1)
                        held = c.speedCurve.indices
                            .filter { c.speedCurve[it].atUs in c.trimStartUs..c.trimEndUs }
                            .minByOrNull { abs((c.speedCurve[it].atUs - c.trimStartUs).toFloat() / span * size.width - start.x) } ?: -1
                    },
                    onDragEnd = { held = -1 },
                    onDragCancel = { held = -1 },
                ) { change, _ ->
                    change.consume()
                    if (held >= 0) {
                        val up = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                        val speed = 2f.pow((up * 2f - 1f) * GRAPH_OCTAVES)
                        vm.setSpeedPoint(held, (speed * 20).roundToInt() / 20f)
                    }
                }
            },
    ) {
        val span = (clip.trimEndUs - clip.trimStartUs).coerceAtLeast(1)
        fun yOf(speed: Float) = size.height * (1f - ((ln(speed) / ln(2f)) / GRAPH_OCTAVES + 1f) / 2f)
        // 1× is the line in the middle.
        drawLine(Palette.Line, Offset(0f, yOf(1f)), Offset(size.width, yOf(1f)), strokeWidth = 1.dp.toPx())
        val path = Path()
        val steps = 80
        for (i in 0..steps) {
            val x = size.width * i / steps
            val y = yOf(speedOn(clip.speedCurve, clip.trimStartUs + span * i / steps))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, Palette.Accent, style = Stroke(width = 2.dp.toPx()))
        clip.speedCurve.forEachIndexed { i, point ->
            if (point.atUs !in clip.trimStartUs..clip.trimEndUs) return@forEachIndexed
            val centre = Offset((point.atUs - clip.trimStartUs).toFloat() / span * size.width, yOf(point.speed))
            drawCircle(Palette.Ink, 7.dp.toPx(), centre)
            drawCircle(if (i == held) Palette.Accent else Palette.Text, 5.dp.toPx(), centre)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Keyframes

/** [shown] is how many keyframes are on the part of the clip or layer that is on the timeline: a trim can hide some. */
private class KeyView(val keys: List<Keyframe>, val shown: Int, val atUs: Long?, val pose: Pose?)

/** The selection's keyframes, the key time under the playhead (null if the playhead is elsewhere) and the pose there. */
private fun keyView(project: Project, selection: Selection, playheadUs: Long): KeyView? = when (selection) {
    is Selection.OfClip -> {
        val index = project.indexOfClip(selection.id)
        project.clips.getOrNull(index)?.let { clip ->
            val local = playheadUs - project.clipStartUs(index)
            val inside = local in 0..clip.durationUs
            val at = clip.keyTimeAt(local.coerceIn(0, clip.durationUs))
            KeyView(clip.keys, clip.keys.count { clip.localOfKey(it.atUs) != null }, at.takeIf { inside }, clip.poseAt(at))
        }
    }
    is Selection.OfOverlay -> project.overlays.firstOrNull { it.id == selection.id }?.let { layer ->
        val local = playheadUs - layer.startUs
        val inside = local in 0..layer.durationUs
        KeyView(layer.keys, layer.keys.count { it.atUs in 0..layer.durationUs }, local.takeIf { inside }, layer.poseAt(local.coerceIn(0, layer.durationUs)))
    }
    else -> null
}

@Composable
internal fun KeyframePanel(project: Project, selection: Selection, vm: EditorViewModel, onDone: () -> Unit) {
    val playhead by vm.playheadUs.collectAsState()
    val view = keyView(project, selection, playhead) ?: return
    val onKey = view.atUs?.let { view.keys.keyNear(it) }
    val pose = view.pose ?: return
    // How many there are goes in the title: a row of three buttons has no room for it.
    val title = if (view.shown == 0) "Keyframes" else "Keyframes · ${view.shown}"
    PanelFrame(title, onDone, actions = { if (view.keys.isNotEmpty()) TextAction("Remove all", vm::clearKeyframes) }) {
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PillRow {
                Pill("Previous", false, { vm.jumpToKeyframe(forward = false) }, icon = Icons.Rounded.ChevronLeft)
                Pill(if (onKey != null) "Remove keyframe" else "Add keyframe", onKey != null, vm::toggleKeyframe)
                Pill("Next", false, { vm.jumpToKeyframe(forward = true) }, icon = Icons.Rounded.ChevronRight)
            }
            if (onKey != null && view.keys.last() !== onKey) {
                PillRow {
                    Text("From here it moves", color = Palette.TextDim, fontSize = 12.sp)
                    Ease.entries.forEach { ease -> Pill(ease.label, onKey.ease == ease, { vm.setKeyEase(ease) }) }
                }
            }
            LabeledSlider(
                "Zoom", "${percent(pose.scale)}%", ln(pose.scale) / ln(2f), -2f..2f,
                onChange = { v -> vm.pose("zoom") { it.copy(scale = 2f.pow(v)) } },
                onReset = { vm.pose("zoom") { it.copy(scale = 1f) } },
                modifier = Modifier.padding(RowPadding),
            )
            LabeledSlider(
                "Turn", "${pose.rotation.roundToInt()}°", pose.rotation.coerceIn(-180f, 180f), -180f..180f,
                onChange = { v -> vm.pose("turn") { it.copy(rotation = v) } },
                onReset = { vm.pose("turn") { it.copy(rotation = 0f) } },
                modifier = Modifier.padding(RowPadding),
            )
            LabeledSlider(
                "Opacity", "${percent(pose.opacity)}%", pose.opacity, 0f..1f,
                onChange = { v -> vm.pose("opacity") { it.copy(opacity = v) } },
                onReset = { vm.pose("opacity") { it.copy(opacity = 1f) } },
                modifier = Modifier.padding(RowPadding),
            )
            Text(
                if (view.keys.isEmpty()) "Add a keyframe, move the playhead, then move, pinch or turn the picture. Cuts adds the second keyframe for you and travels between them."
                else "Any change you make at the playhead lands on the keyframe there, or makes a new one.",
                color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Punch-ins

@Composable
internal fun PunchPanel(project: Project, clip: Clip, vm: EditorViewModel, onDone: () -> Unit) {
    var amount by remember { mutableFloatStateOf(DEFAULT_PUNCH) }
    val sentences = remember(project.transcripts, clip.uri, clip.trimStartUs, clip.trimEndUs) { vm.sentencesIn(project, clip) }
    val jumpCuts = remember(project.clips) { project.jumpCutRuns().sumOf { it.count() - 1 } }
    PanelFrame("Punch in", onDone) {
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LabeledSlider(
                "How close", "${(amount * 100).roundToInt()}%", amount, 0.04f..MAX_PUNCH,
                onChange = { amount = it },
                onReset = { amount = DEFAULT_PUNCH },
                modifier = Modifier.padding(RowPadding),
            )
            PillRow {
                Pill(
                    if (sentences >= 2) "On each sentence · $sentences" else "On each sentence",
                    false, { vm.punchInOnSentences(amount) },
                )
                Pill(
                    if (jumpCuts > 0) "On every jump cut · $jumpCuts" else "On every jump cut",
                    false, { vm.punchInOnJumpCuts(amount) },
                )
            }
            Text(
                when {
                    sentences >= 2 -> "The picture jumps a little closer at every other sentence and back at the next, so one take looks like a cut sequence. This replaces the clip's keyframes."
                    jumpCuts > 0 -> "Clips cut from one take sit side by side here. Every other one moves a little closer, so the jumps look meant."
                    else -> "Works on a clip with captions (it punches in on sentences), or after Cut pauses (it punches in on the jump cuts)."
                },
                color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(RowPadding),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Volume points

/** The volume slider and its points, shared by clips and sounds. */
@Composable
internal fun VolumeOverTime(project: Project, selection: Selection, vm: EditorViewModel, muted: Boolean, pointCount: Int) {
    val playhead by vm.playheadUs.collectAsState()
    val (volume, onPoint) = vm.volumeNow(project, selection, playhead) ?: return
    LabeledSlider(
        if (pointCount > 0) "Volume here" else "Volume",
        if (muted) "Muted" else "${percent(volume)}%",
        if (muted) 0f else volume, 0f..2f,
        onChange = { vm.setVolume(it) },
        onReset = { vm.setVolume(1f) },
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = RowSpacing, modifier = Modifier.padding(bottom = 2.dp)) {
        Pill(if (onPoint) "Remove point" else "Add point here", onPoint, vm::toggleVolumePoint)
        if (pointCount > 0) {
            Text(if (pointCount == 1) "1 point" else "$pointCount points", color = Palette.TextDim, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            TextAction("Remove all", vm::clearVolumePoints)
        } else {
            Text("Points let the volume change over time", color = Palette.TextFaint, fontSize = 12.sp, maxLines = 1)
        }
    }
}
