package com.cuts.editor.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cuts.editor.cuts
import com.cuts.editor.data.Waveform
import com.cuts.editor.model.MAX_VOLUME
import com.cuts.editor.model.averageSpeed
import com.cuts.editor.model.hasSpeedCurve
import com.cuts.editor.model.localOfKey
import com.cuts.editor.model.volumeAt
import com.cuts.editor.model.AudioClip
import com.cuts.editor.model.AudioKind
import com.cuts.editor.model.Clip
import com.cuts.editor.model.Cue
import com.cuts.editor.model.Overlay
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.Project
import com.cuts.editor.model.Stretch
import com.cuts.editor.model.Transition
import com.cuts.editor.model.audioLaneCount
import com.cuts.editor.model.beatTimes
import com.cuts.editor.model.clipBoundaries
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.formatTime
import com.cuts.editor.model.overlayLaneCount
import com.cuts.editor.ui.theme.Palette
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val RulerHeight = 22.dp
private val TrackHeight = 56.dp
private val LaneHeight = 26.dp
private val LaneGap = 4.dp
private val TileWidth = 44.dp
private val HandleWidth = 18.dp

/** How close, on screen, a dragged edge has to come to a beat or a cut before it jumps onto it. */
private val SnapDistance = 8.dp

/**
 * The timeline. The playhead is fixed in the middle and the tracks slide underneath it, which is
 * the model CapCut and Edits use: one thumb scrubs, two fingers zoom, and "where am I" is always
 * the centre of the screen.
 *
 * Scrolling moves 60 times a second, so positions are read during layout rather than
 * composition. Only a coarse "which screenful are we on" value triggers recomposition, and it
 * decides which clips and thumbnails exist at all.
 */
@Composable
fun Timeline(
    project: Project,
    playhead: State<Long>,
    selection: Selection,
    vm: EditorViewModel,
    onAddMedia: () -> Unit,
    onAddAudio: () -> Unit,
    onAddText: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val minPxPerSec = with(density) { 6.dp.toPx() }
    val maxPxPerSec = with(density) { 520.dp.toPx() }
    var pxPerSec by rememberSaveable { mutableFloatStateOf(with(density) { 64.dp.toPx() }) }
    val pxPerUs = pxPerSec / 1_000_000f
    val pxPerUsNow by rememberUpdatedState(pxPerUs)

    val scrollState = rememberScrollableState { delta ->
        val before = vm.playheadUs.value
        vm.scrubBy((-delta / pxPerUsNow).toLong())
        val moved = vm.playheadUs.value - before
        // Report only what was used, so flings stop dead at either end of the project.
        -(moved * pxPerUsNow)
    }
    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.isScrollInProgress }.collect { if (it) vm.scrubStart() else vm.scrubEnd() }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .background(Palette.Ink)
            .pointerInput(Unit) {
                // Two fingers zoom. Handled on the initial pass so it wins over scrolling.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } >= 2) {
                            val zoom = event.calculateZoom()
                            if (zoom != 1f) pxPerSec = (pxPerSec * zoom).coerceIn(minPxPerSec, maxPxPerSec)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .scrollable(scrollState, Orientation.Horizontal)
            .pointerInput(Unit) { detectTapGestures { vm.select(Selection.None) } },
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val centerX = widthPx / 2f
        val halfScreen = max(1f, widthPx / 2f)

        // Which half-screen the playhead is in. Changes a few times per second at most.
        val page by remember(pxPerUs, halfScreen) {
            derivedStateOf { floor(playhead.value * pxPerUs / halfScreen).toInt() }
        }
        // Content range (in pixels from time zero) that is worth composing.
        val windowStart = (page - 2) * halfScreen
        val windowEnd = (page + 3) * halfScreen

        val bounds = remember(project.clips) { project.clipBoundaries() }
        val totalUs = bounds.last()

        fun offsetFor(timeUs: Long, plusPx: Float = 0f): Modifier = Modifier.offset {
            IntOffset((centerX + (timeUs - playhead.value) * pxPerUs + plusPx).roundToInt(), 0)
        }

        Column(Modifier.fillMaxSize()) {
            val beats = remember(project.audio) { project.beatTimes().toLongArray() }
            Ruler(
                playhead = playhead, pxPerSec = pxPerSec, totalUs = totalUs, beats = beats, coverUs = project.coverUs,
                modifier = Modifier.fillMaxWidth().height(RulerHeight),
            )

            val pauseMarks by vm.pauseMarks.collectAsState()
            // ---- Main track ----
            Box(Modifier.fillMaxWidth().height(TrackHeight)) {
                project.clips.forEachIndexed { index, clip ->
                    val startPx = bounds[index] * pxPerUs
                    val endPx = bounds[index + 1] * pxPerUs
                    if (endPx < windowStart || startPx > windowEnd) return@forEachIndexed
                    // Only the part of an item near the screen is laid out. A long clip, zoomed
                    // in, is far wider than a layout can be.
                    val sliceFrom = max(0f, windowStart - startPx)
                    androidx.compose.runtime.key(clip.id) {
                        ClipItem(
                            clip = clip,
                            widthPx = endPx - startPx,
                            sliceFromPx = sliceFrom,
                            sliceToPx = min(endPx, windowEnd) - startPx,
                            visibleFromPx = windowStart - startPx,
                            visibleToPx = windowEnd - startPx,
                            pxPerUs = pxPerUs,
                            selected = selection == Selection.OfClip(clip.id),
                            vm = vm,
                            modifier = offsetFor(bounds[index], sliceFrom),
                            going = pauseMarks?.takeIf { it.clipId == clip.id }?.going.orEmpty(),
                        )
                    }
                }
                // Cut markers: tap one to choose the transition across that cut.
                for (index in 1 until project.clips.size) {
                    val px = bounds[index] * pxPerUs
                    if (px < windowStart || px > windowEnd) continue
                    val clip = project.clips[index]
                    // A selected clip's trim handles sit exactly here and must stay grabbable.
                    val besideSelection = selection == Selection.OfClip(clip.id) ||
                        selection == Selection.OfClip(project.clips[index - 1].id)
                    if (besideSelection) continue
                    CutMarker(
                        active = clip.transitionIn != Transition.NONE,
                        onClick = { vm.openTransition(clip.id) },
                        modifier = offsetFor(bounds[index]).align(Alignment.CenterStart),
                    )
                }
                if (project.clips.isEmpty()) {
                    Text(
                        "Your clips will appear here",
                        color = Palette.TextFaint,
                        fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }

            // ---- Layers and audio ----
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(top = LaneGap),
                verticalArrangement = Arrangement.spacedBy(LaneGap),
            ) {
                val overlayLanes = project.overlayLaneCount
                val audioLanes = project.audioLaneCount
                // Captions get one lane of their own, nearest the picture they are written over.
                val cues = rememberCues(project)
                if (cues.isNotEmpty()) {
                    val editing by vm.editingCue.collectAsState()
                    Box(Modifier.fillMaxWidth().height(LaneHeight)) {
                        // Only the captions near the playhead exist; an hour of talk has a thousand.
                        val firstShown = cues.indexOfFirst { it.endUs * pxPerUs >= windowStart }
                        if (firstShown >= 0) {
                            var i = firstShown
                            while (i < cues.size && cues[i].startUs * pxPerUs <= windowEnd) {
                                val cue = cues[i]
                                androidx.compose.runtime.key(cue.startUs) {
                                    CueItem(
                                        cue = cue,
                                        widthPx = (cue.endUs - cue.startUs) * pxPerUs,
                                        faded = !project.captionStyle.visible,
                                        selected = editing != null && editing == cue.source,
                                        onClick = { vm.editCue(cue) },
                                        modifier = offsetFor(cue.startUs),
                                    )
                                }
                                i++
                            }
                        }
                    }
                }
                for (lane in 0 until overlayLanes) {
                    Box(Modifier.fillMaxWidth().height(LaneHeight)) {
                        project.overlays.forEach { overlay ->
                            if (overlay.lane != lane) return@forEach
                            val startPx = overlay.startUs * pxPerUs
                            val endPx = overlay.endUs * pxPerUs
                            if (endPx < windowStart || startPx > windowEnd) return@forEach
                            androidx.compose.runtime.key(overlay.id) {
                                val sliceFrom = max(0f, windowStart - startPx)
                                OverlayItem(
                                    overlay = overlay,
                                    widthPx = endPx - startPx,
                                    sliceFromPx = sliceFrom,
                                    sliceToPx = min(endPx, windowEnd) - startPx,
                                    pxPerUs = pxPerUs,
                                    selected = selection == Selection.OfOverlay(overlay.id),
                                    vm = vm,
                                    modifier = offsetFor(overlay.startUs, sliceFrom),
                                )
                            }
                        }
                    }
                }
                for (lane in 0 until audioLanes) {
                    Box(Modifier.fillMaxWidth().height(LaneHeight)) {
                        project.audio.forEach { audio ->
                            if (audio.lane != lane) return@forEach
                            val startPx = audio.startUs * pxPerUs
                            val endPx = audio.endUs * pxPerUs
                            if (endPx < windowStart || startPx > windowEnd) return@forEach
                            androidx.compose.runtime.key(audio.id) {
                                val sliceFrom = max(0f, windowStart - startPx)
                                AudioItem(
                                    audio = audio,
                                    widthPx = endPx - startPx,
                                    sliceFromPx = sliceFrom,
                                    sliceToPx = min(endPx, windowEnd) - startPx,
                                    visibleFromPx = windowStart - startPx,
                                    visibleToPx = windowEnd - startPx,
                                    pxPerUs = pxPerUs,
                                    selected = selection == Selection.OfAudio(audio.id),
                                    vm = vm,
                                    modifier = offsetFor(audio.startUs, sliceFrom),
                                )
                            }
                        }
                    }
                }
                // Empty lanes double as shortcuts, so a new user can see what belongs there.
                if (project.clips.isNotEmpty()) {
                    if (audioLanes == 0) LaneHint(Icons.Rounded.MusicNote, "Add audio", onAddAudio, offsetFor(0L))
                    if (overlayLanes == 0) LaneHint(Icons.Rounded.TextFields, "Add text", onAddText, offsetFor(0L))
                }
            }
        }

        // Playhead.
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = RulerHeight - 6.dp)
                .width(2.dp)
                .fillMaxHeight()
                .background(Palette.Text, RoundedCornerShape(1.dp)),
        )

        // Add-media button, pinned to the right edge of the main track.
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = RulerHeight + (TrackHeight - 40.dp) / 2, end = 10.dp)
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Palette.Text)
                .clickable(role = Role.Button, onClickLabel = "Add media", onClick = onAddMedia),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Add media", tint = Palette.Ink)
        }
    }
}

@Composable
private fun Ruler(
    playhead: State<Long>,
    pxPerSec: Float,
    totalUs: Long,
    beats: LongArray,
    coverUs: Long?,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer(cacheSize = 48)
    val labelStyle = remember { TextStyle(color = Palette.TextFaint, fontSize = 10.sp) }
    val minGapPx = with(LocalDensity.current) { 72.dp.toPx() }
    Canvas(modifier) {
        val stepSec = RULER_STEPS.firstOrNull { it * pxPerSec >= minGapPx } ?: RULER_STEPS.last()
        val stepUs = (stepSec * 1_000_000).toLong()
        val pxPerUs = pxPerSec / 1_000_000f
        val center = size.width / 2f
        val now = playhead.value
        val firstUs = max(0L, now - (center / pxPerUs).toLong())
        val lastUs = min(totalUs, now + (center / pxPerUs).toLong())
        var tick = (firstUs / stepUs) * stepUs
        while (tick <= lastUs) {
            val x = center + (tick - now) * pxPerUs
            drawText(
                textMeasurer = measurer,
                text = formatTime(tick, tenths = stepSec < 1f),
                topLeft = Offset(x + 4f, 2f),
                style = labelStyle,
            )
            drawRect(Palette.Line, topLeft = Offset(x, size.height - 8f), size = Size(1.5f, 8f))
            // A minor tick halfway to the next label.
            val half = x + stepUs / 2 * pxPerUs
            drawRect(Palette.Line, topLeft = Offset(half, size.height - 4f), size = Size(1.5f, 4f))
            tick += stepUs
        }

        // Beats: a dot each, unless they would run into one another at this zoom.
        if (beats.size >= 2 && (beats[1] - beats[0]) * pxPerUs >= 5.dp.toPx() || beats.size == 1) {
            val radius = 1.75.dp.toPx()
            var i = beats.binarySearch(firstUs).let { if (it < 0) -it - 1 else it }
            while (i < beats.size && beats[i] <= lastUs) {
                drawCircle(Palette.Accent, radius, Offset(center + (beats[i] - now) * pxPerUs, size.height - radius - 1f))
                i++
            }
        }

        // The cover frame: a small flag.
        if (coverUs != null && coverUs in firstUs..lastUs) {
            val x = center + (coverUs - now) * pxPerUs
            val h = 9.dp.toPx()
            val flag = androidx.compose.ui.graphics.Path().apply {
                moveTo(x, size.height); lineTo(x, size.height - h); lineTo(x + h * 0.8f, size.height - h * 0.7f); lineTo(x, size.height - h * 0.4f)
            }
            drawPath(flag, Palette.Text)
            drawRect(Palette.Text, topLeft = Offset(x - 0.75f, size.height - h), size = Size(1.5f, h))
        }
    }
}

private val RULER_STEPS = floatArrayOf(0.1f, 0.25f, 0.5f, 1f, 2f, 5f, 10f, 15f, 30f, 60f, 120f, 300f)

// ---------------------------------------------------------------------------------------------
// Main-track clip

@Composable
private fun ClipItem(
    clip: Clip,
    widthPx: Float,
    /** The part of the clip that is laid out, in pixels from its start. */
    sliceFromPx: Float,
    sliceToPx: Float,
    visibleFromPx: Float,
    visibleToPx: Float,
    pxPerUs: Float,
    selected: Boolean,
    vm: EditorViewModel,
    modifier: Modifier = Modifier,
    /** Parts of the clip's file that are about to be cut out, shaded so they can be seen first. */
    going: List<Stretch> = emptyList(),
) {
    val density = LocalDensity.current
    val tilePx = with(density) { TileWidth.toPx() }
    val currentClip by rememberUpdatedState(clip)
    val currentPxPerUs by rememberUpdatedState(pxPerUs)
    val snapPx = with(density) { SnapDistance.toPx() }
    val feedback = rememberSnapFeedback()

    Box(modifier.spanWidth(sliceToPx - sliceFromPx).fillMaxHeight().padding(horizontal = 1.dp)) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(8.dp))
                .background(Palette.SurfaceHigh)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { vm.select(if (selected) Selection.None else Selection.OfClip(clip.id)) },
                    onLongClickLabel = "Reorder",
                    onLongClick = {
                        vm.select(Selection.OfClip(clip.id))
                        vm.openReorder()
                    },
                ),
        ) {
            // Filmstrip: only the tiles inside the composed window exist.
            val tileCount = max(1, ceil(widthPx / tilePx).toInt())
            val first = max(0, floor(visibleFromPx / tilePx).toInt())
            val last = min(tileCount - 1, ceil(visibleToPx / tilePx).toInt())
            for (i in first..last) {
                // Through the clip's own map of timeline to footage, so a speed curve shows in the strip.
                val centreUs = if (clip.isImage) 0L else clip.timing.sourceAt(((i + 0.5f) * tilePx / pxPerUs).toLong())
                val timeUs = if (clip.isImage) 0L else centreUs.coerceIn(clip.trimStartUs, max(clip.trimStartUs, clip.trimEndUs - 1))
                FilmTile(
                    uri = clip.uri,
                    clip = clip,
                    timeUs = timeUs,
                    modifier = Modifier.offset { IntOffset((i * tilePx - sliceFromPx).roundToInt(), 0) }.width(TileWidth).fillMaxHeight(),
                )
            }

            if (going.isNotEmpty()) {
                Box(
                    Modifier.fillMaxSize().drawBehind {
                        for (stretch in going) {
                            val from = clip.timing.localAt(stretch.startUs) * pxPerUs - sliceFromPx
                            val to = clip.timing.localAt(stretch.endUs) * pxPerUs - sliceFromPx
                            drawRect(Palette.Danger.copy(alpha = 0.55f), topLeft = Offset(from, 0f), size = Size(max(1f, to - from), size.height))
                        }
                    },
                )
            }

            // Keyframes: a diamond along the bottom edge at each. Volume points: a dot along the top.
            if (clip.keys.isNotEmpty() || clip.volumeKeys.isNotEmpty()) {
                Box(
                    Modifier.fillMaxSize().drawBehind {
                        val r = 4.dp.toPx()
                        for (key in clip.keys) {
                            val local = clip.localOfKey(key.atUs) ?: continue
                            diamond(local * pxPerUs - sliceFromPx, size.height - r - 3.dp.toPx(), r)
                        }
                        if (!clip.isImage) for (point in clip.volumeKeys) {
                            if (point.atUs < clip.trimStartUs || point.atUs > clip.trimEndUs) continue
                            val x = clip.timing.localAt(point.atUs) * pxPerUs - sliceFromPx
                            drawCircle(Color.Black, 3.5.dp.toPx(), Offset(x, 22.dp.toPx()))
                            drawCircle(Palette.Accent, 2.5.dp.toPx(), Offset(x, 22.dp.toPx()))
                        }
                    },
                )
            }

            // Badges.
            Row(
                Modifier
                    .padding(start = if (selected) HandleWidth + 4.dp else 4.dp, top = 4.dp)
                    .background(Color(0x99000000), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(formatTime(clip.durationUs), color = Palette.Text, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                if (clip.hasSpeedCurve) {
                    Text("curve", color = Palette.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                } else if (clip.speed != 1f) {
                    Text("${trimSpeed(clip.speed)}×", color = Palette.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
                if (clip.reversedFrom != null) {
                    Icon(Icons.Rounded.FastRewind, contentDescription = "Reversed", tint = Palette.Accent, modifier = Modifier.size(12.dp))
                }
                if (clip.hasAudio && (clip.muted || clip.volume == 0f)) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = "Muted", tint = Palette.Text, modifier = Modifier.size(11.dp))
                }
            }
        }

        if (selected) {
            Box(Modifier.fillMaxSize().border(2.dp, Palette.Text, RoundedCornerShape(8.dp)))
            val drag = remember { DragMemory<Clip>() }
            // A handle is only there if that end of the clip is.
            if (sliceFromPx <= 0.5f) TrimHandle(
                alignment = Alignment.CenterStart,
                onStart = { drag.begin(currentClip); vm.pause() },
                onDelta = { px ->
                    val base = drag.base ?: return@TrimHandle
                    val sourceDelta = (drag.add(px) / currentPxPerUs * base.averageSpeed).toLong()
                    feedback.report(vm.trimClipStart(base, sourceDelta, (snapPx / currentPxPerUs).toLong()))
                },
                onEnd = vm::endTrim,
            )
            if (sliceToPx >= widthPx - 0.5f) TrimHandle(
                alignment = Alignment.CenterEnd,
                onStart = { drag.begin(currentClip); vm.pause() },
                onDelta = { px ->
                    val base = drag.base ?: return@TrimHandle
                    val sourceDelta = (drag.add(px) / currentPxPerUs * base.averageSpeed).toLong()
                    feedback.report(vm.trimClipEnd(base, sourceDelta, (snapPx / currentPxPerUs).toLong()))
                },
                onEnd = vm::endTrim,
            )
        }
    }
}

private fun trimSpeed(speed: Float): String {
    val rounded = (speed * 100).roundToInt() / 100f
    return if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString()
}

/** A tick under the finger at the moment something snaps into place, and not again until it lets go. */
private class SnapFeedback(private val haptics: HapticFeedback) {
    private var snapped = false

    fun report(now: Boolean) {
        if (now && !snapped) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        snapped = now
    }
}

@Composable
private fun rememberSnapFeedback(): SnapFeedback {
    val haptics = LocalHapticFeedback.current
    return remember(haptics) { SnapFeedback(haptics) }
}

/** Remembers where a drag started so each delta can be applied to the original, not the last value. */
private class DragMemory<T> {
    var base: T? = null
        private set
    private var total = 0f

    fun begin(value: T) {
        base = value
        total = 0f
    }

    fun add(deltaPx: Float): Float {
        total += deltaPx
        return total
    }
}

@Composable
private fun FilmTile(uri: String, clip: Clip, timeUs: Long, modifier: Modifier = Modifier) {
    val thumbnails = LocalContext.current.cuts.thumbnails
    val bucket = timeUs / 500_000L
    val bitmap by produceState<ImageBitmap?>(thumbnails.cached(uri, timeUs)?.asImageBitmap(), uri, bucket) {
        value = thumbnails.frame(uri, clip.kind, timeUs)?.asImageBitmap()
    }
    Box(modifier.background(Palette.SurfaceHigh)) {
        bitmap?.let {
            Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.TrimHandle(
    alignment: Alignment,
    onStart: () -> Unit,
    onDelta: (Float) -> Unit,
    onEnd: () -> Unit,
    width: Dp = HandleWidth,
) {
    val state = rememberDraggableState { onDelta(it) }
    Box(
        modifier = Modifier
            .align(alignment)
            .width(width)
            .fillMaxHeight()
            .background(
                Palette.Text,
                if (alignment == Alignment.CenterStart) RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)
                else RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp),
            )
            .draggable(
                state = state,
                orientation = Orientation.Horizontal,
                onDragStarted = { onStart() },
                onDragStopped = { onEnd() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(3.dp).height(14.dp).background(Palette.Ink, CircleShape))
    }
}

@Composable
private fun CutMarker(active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .offset(x = (-13).dp)
            .size(26.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (active) Palette.Accent else Palette.Text)
            .clickable(role = Role.Button, onClickLabel = "Transition", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        // Two triangles meeting: the universal "transition" glyph.
        Canvas(Modifier.size(12.dp)) {
            val ink = Palette.Ink
            val w = size.width
            val h = size.height
            val left = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, 0f); lineTo(w * 0.46f, h / 2); lineTo(0f, h); close()
            }
            val right = androidx.compose.ui.graphics.Path().apply {
                moveTo(w, 0f); lineTo(w * 0.54f, h / 2); lineTo(w, h); close()
            }
            drawPath(left, ink)
            drawPath(right, ink)
        }
    }
}

@Composable
private fun LaneHint(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(Modifier.fillMaxWidth().height(LaneHeight)) {
        Row(
            modifier = modifier
                .fillMaxHeight()
                .clip(RoundedCornerShape(6.dp))
                .background(Palette.Surface)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = null, tint = Palette.TextDim, modifier = Modifier.size(14.dp))
            Text(label, color = Palette.TextDim, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/**
 * Lays an item out [widthPx] wide even when that is wider than the screen. A plain width is cut
 * down to what the parent offers, which on the timeline is one screen: anything longer would
 * stop short. The item's left edge stays where it was put.
 */
private fun Modifier.spanWidth(widthPx: Float): Modifier = layout { measurable, constraints ->
    val width = widthPx.roundToInt().coerceIn(0, MAX_ITEM_PX)
    val placeable = measurable.measure(Constraints(minWidth = width, maxWidth = width, minHeight = constraints.minHeight, maxHeight = constraints.maxHeight))
    layout(width.coerceIn(constraints.minWidth, constraints.maxWidth), placeable.height) { placeable.place(0, 0) }
}

// Far more than the few screens' worth that is ever laid out, and well inside what a layout can hold.
private const val MAX_ITEM_PX = 30_000

// ---------------------------------------------------------------------------------------------
// Lane items

/** One caption on the caption lane. Tap it to read, correct or remove it. */
@Composable
private fun CueItem(cue: Cue, widthPx: Float, faded: Boolean, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.spanWidth(widthPx).fillMaxHeight().padding(horizontal = 0.5.dp)) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(5.dp))
                .background(Palette.LaneCaption.copy(alpha = if (faded) 0.35f else if (selected) 1f else 0.85f))
                .then(if (selected) Modifier.border(1.5.dp, Palette.Text, RoundedCornerShape(5.dp)) else Modifier)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = "Edit caption",
                    onClick = onClick,
                )
                .padding(horizontal = 5.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(cue.text, color = Palette.Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Clip, softWrap = false)
        }
    }
}

@Composable
private fun OverlayItem(
    overlay: Overlay,
    widthPx: Float,
    sliceFromPx: Float,
    sliceToPx: Float,
    pxPerUs: Float,
    selected: Boolean,
    vm: EditorViewModel,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(overlay)
    val scale by rememberUpdatedState(pxPerUs)
    val (color, icon, label) = when (val c = overlay.content) {
        is OverlayContent.Text -> Triple(Palette.LaneText, Icons.Rounded.TextFields, c.text.replace('\n', ' ').ifBlank { "Text" })
        is OverlayContent.Emoji -> Triple(Palette.LaneSticker, null, c.emoji)
        is OverlayContent.Image -> Triple(Palette.LaneImage, Icons.Rounded.Image, "Image")
    }
    val drag = remember { DragMemory<Overlay>() }
    val snapPx = with(LocalDensity.current) { SnapDistance.toPx() }
    val feedback = rememberSnapFeedback()
    LaneBar(
        widthPx = widthPx,
        sliceFromPx = sliceFromPx,
        sliceToPx = sliceToPx,
        color = color,
        icon = icon,
        label = label,
        selected = selected,
        onClick = { vm.select(if (selected) Selection.None else Selection.OfOverlay(overlay.id)) },
        onDragStart = { drag.begin(current) },
        onMove = { px ->
            val base = drag.base ?: return@LaneBar
            feedback.report(vm.moveOverlay(base, (drag.add(px) / scale).toLong(), (snapPx / scale).toLong()))
        },
        onTrimStart = { px ->
            val base = drag.base ?: return@LaneBar
            feedback.report(vm.trimOverlayStart(base, (drag.add(px) / scale).toLong(), (snapPx / scale).toLong()))
        },
        onTrimEnd = { px ->
            val base = drag.base ?: return@LaneBar
            feedback.report(vm.trimOverlayEnd(base, (drag.add(px) / scale).toLong(), (snapPx / scale).toLong()))
        },
        modifier = modifier,
        decoration = if (overlay.keys.isEmpty()) null else {
            {
                val r = 3.5.dp.toPx()
                for (key in overlay.keys) if (key.atUs in 0..overlay.durationUs) diamond(key.atUs * pxPerUs, size.height - r - 1.5.dp.toPx(), r)
            }
        },
    )
}

/** A keyframe mark: a small white diamond with a dark edge, so it reads on any picture. */
private fun DrawScope.diamond(x: Float, y: Float, r: Float) {
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(x, y - r); lineTo(x + r, y); lineTo(x, y + r); lineTo(x - r, y); close()
    }
    drawPath(path, Color.White)
    drawPath(path, Color.Black, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()))
}

@Composable
private fun AudioItem(
    audio: AudioClip,
    widthPx: Float,
    sliceFromPx: Float,
    sliceToPx: Float,
    visibleFromPx: Float,
    visibleToPx: Float,
    pxPerUs: Float,
    selected: Boolean,
    vm: EditorViewModel,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(audio)
    val scale by rememberUpdatedState(pxPerUs)
    val voice = audio.kind == AudioKind.VOICE
    val drag = remember { DragMemory<AudioClip>() }
    val snapPx = with(LocalDensity.current) { SnapDistance.toPx() }
    val feedback = rememberSnapFeedback()
    val waveforms = LocalContext.current.cuts.waveforms
    // Decoded once in the background; the bar is plain until the shape arrives.
    val wave by produceState<Waveform?>(null, audio.uri) { value = waveforms.of(audio.uri, audio.sourceDurationUs) }
    LaneBar(
        widthPx = widthPx,
        sliceFromPx = sliceFromPx,
        sliceToPx = sliceToPx,
        color = if (voice) Palette.LaneVoice else Palette.LaneMusic,
        icon = if (voice) Icons.Rounded.Mic else Icons.Rounded.MusicNote,
        label = audio.name,
        selected = selected,
        onClick = { vm.select(if (selected) Selection.None else Selection.OfAudio(audio.id)) },
        onDragStart = { drag.begin(current) },
        onMove = { px ->
            val base = drag.base ?: return@LaneBar
            feedback.report(vm.moveAudio(base, (drag.add(px) / scale).toLong(), (snapPx / scale).toLong()))
        },
        onTrimStart = { px ->
            val base = drag.base ?: return@LaneBar
            feedback.report(vm.trimAudioStart(base, (drag.add(px) / scale).toLong(), (snapPx / scale).toLong()))
        },
        onTrimEnd = { px ->
            val base = drag.base ?: return@LaneBar
            feedback.report(vm.trimAudioEnd(base, (drag.add(px) / scale).toLong(), (snapPx / scale).toLong()))
        },
        modifier = modifier,
        decoration = {
            val shape = wave
            val from = max(0f, visibleFromPx)
            val to = min(widthPx, visibleToPx)
            if (shape != null && to > from) {
                // One bar every three pixels, as tall as the loudest moment it stands for.
                val step = 3.dp.toPx().coerceAtLeast(2f)
                val ink = Palette.Ink.copy(alpha = 0.32f)
                val mid = size.height / 2f
                var x = floor(from / step) * step
                while (x < to) {
                    val startUs = audio.trimStartUs + (x / pxPerUs).toLong()
                    val endUs = audio.trimStartUs + ((x + step) / pxPerUs).toLong()
                    val half = max(1f, shape.peakOver(startUs, max(endUs, startUs + 1)) * (mid - 2f))
                    drawLine(ink, Offset(x + step / 2, mid - half), Offset(x + step / 2, mid + half), strokeWidth = step * 0.6f)
                    x += step
                }
            }
            // Volume that changes over time: the line it follows, with a dot at each point.
            if (audio.volumeKeys.isNotEmpty()) {
                val line = Palette.Ink.copy(alpha = 0.85f)
                fun yOf(volume: Float) = size.height - 3.dp.toPx() - (volume / MAX_VOLUME).coerceIn(0f, 1f) * (size.height - 6.dp.toPx())
                var lastX = from
                var lastY = yOf(audio.volumeAt(audio.trimStartUs + (from / pxPerUs).toLong()))
                for (point in audio.volumeKeys) {
                    val x = ((point.atUs - audio.trimStartUs) * pxPerUs).coerceIn(from, to)
                    val y = yOf(point.volume)
                    drawLine(line, Offset(lastX, lastY), Offset(x, y), strokeWidth = 1.5.dp.toPx())
                    if (point.atUs in audio.trimStartUs..audio.trimEndUs) drawCircle(line, 3.dp.toPx(), Offset(x, y))
                    lastX = x
                    lastY = y
                }
                drawLine(line, Offset(lastX, lastY), Offset(to, yOf(audio.volumeAt(audio.trimStartUs + (to / pxPerUs).toLong()))), strokeWidth = 1.5.dp.toPx())
            }
            // Beats: a notch along the bottom edge.
            if (audio.beats.isNotEmpty()) {
                val notch = 5.dp.toPx()
                for (beat in audio.beats) {
                    if (beat < audio.trimStartUs || beat > audio.trimEndUs) continue
                    val x = (beat - audio.trimStartUs) * pxPerUs
                    if (x < from || x > to) continue
                    drawLine(Palette.Ink, Offset(x, size.height - notch), Offset(x, size.height), strokeWidth = 1.5.dp.toPx())
                }
            }
        },
    )
}

/** A bar on a lane. Tap to select; once selected, drag the body to move it or an end to trim. */
@Composable
private fun LaneBar(
    widthPx: Float,
    /** The part of the bar that is laid out, in pixels from its start. */
    sliceFromPx: Float,
    sliceToPx: Float,
    color: Color,
    icon: ImageVector?,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onDragStart: () -> Unit,
    onMove: (Float) -> Unit,
    onTrimStart: (Float) -> Unit,
    onTrimEnd: (Float) -> Unit,
    modifier: Modifier = Modifier,
    /** Drawn over the bar's colour and under its label: a waveform, beat marks. Measured from the bar's start. */
    decoration: (DrawScope.() -> Unit)? = null,
) {
    val moveState = rememberDraggableState { onMove(it) }
    Box(modifier.spanWidth(sliceToPx - sliceFromPx).fillMaxHeight().padding(horizontal = 1.dp)) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(6.dp))
                .background(color.copy(alpha = if (selected) 1f else 0.82f))
                .then(if (decoration != null) Modifier.drawBehind { translate(left = -sliceFromPx) { decoration() } } else Modifier)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                )
                .then(
                    if (selected) Modifier.draggable(
                        state = moveState,
                        orientation = Orientation.Horizontal,
                        onDragStarted = { onDragStart() },
                    ) else Modifier,
                )
                .padding(horizontal = if (selected) 16.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = Palette.Ink, modifier = Modifier.size(13.dp))
            Text(
                label,
                color = Palette.Ink,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Clip,
                softWrap = false,
            )
        }
        if (selected) {
            Box(Modifier.fillMaxSize().border(1.5.dp, Palette.Text, RoundedCornerShape(6.dp)))
            if (sliceFromPx <= 0.5f) TrimHandle(Alignment.CenterStart, onStart = onDragStart, onDelta = onTrimStart, onEnd = {}, width = 14.dp)
            if (sliceToPx >= widthPx - 0.5f) TrimHandle(Alignment.CenterEnd, onStart = onDragStart, onDelta = onTrimEnd, onEnd = {}, width = 14.dp)
        }
    }
}

/** Seconds shown in the transport bar: "0:03.2 / 0:15.0". */
@Composable
fun TimeReadout(playhead: State<Long>, project: Project, modifier: Modifier = Modifier) {
    val total = project.durationUs
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(formatTime(playhead.value), color = Palette.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Text(" / ${formatTime(total)}", color = Palette.TextFaint, fontSize = 12.sp)
        Spacer(Modifier.width(2.dp))
    }
}
