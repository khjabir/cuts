package com.cuts.editor.ui.editor

import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.cuts.editor.cuts
import com.cuts.editor.engine.effects.OVERLAY_REFERENCE_SIDE
import com.cuts.editor.engine.export.Guide
import com.cuts.editor.engine.export.SafeZone
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.Overlay
import com.cuts.editor.model.PixelSize
import com.cuts.editor.model.Project
import com.cuts.editor.model.poseAt
import com.cuts.editor.model.formatTime
import com.cuts.editor.ui.theme.Palette
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The canvas. Video is drawn by Media3 straight into a SurfaceView; Compose only draws the
 * selection frame on top and turns touches into edits.
 */
@Composable
fun PreviewPane(
    project: Project,
    playhead: State<Long>,
    selection: Selection,
    vm: EditorViewModel,
    onAddMedia: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.background(Palette.Ink), contentAlignment = Alignment.Center) {
        if (project.clips.isEmpty()) {
            EmptyCanvas(onAddMedia)
            return@BoxWithConstraints
        }
        // Largest box with the canvas' shape that fits the space available.
        val ratio = project.ratio.value
        val boxRatio = maxWidth.value / maxHeight.value.coerceAtLeast(1f)
        val canvasModifier = if (ratio > boxRatio) Modifier.width(maxWidth).height(maxWidth / ratio)
        else Modifier.height(maxHeight).width(maxHeight * ratio)

        val bitmaps = LocalContext.current.cuts.overlayBitmaps
        // Overlay sizes are needed for hit-testing and for the selection frame. Measuring means
        // rendering (and for images, decoding), so it happens off the main thread.
        val sizes by produceState(emptyMap<String, PixelSize>(), project.overlays, project.ratio) {
            value = withContext(Dispatchers.Default) {
                project.overlays.associate { it.id to bitmaps.sizeOf(it.content, project.ratio) }
            }
        }
        val currentProject by rememberUpdatedState(project)
        val currentSizes by rememberUpdatedState(sizes)

        Box(canvasModifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp))) {
            // A new canvas shape gets a new surface, so no driver is ever asked to resize one.
            key(project.ratio) {
                AndroidView(
                    factory = { context -> SurfaceView(context).also { vm.engine.attach(it) } },
                    onRelease = { vm.engine.detach(it) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { tap ->
                            val hit = hitTest(currentProject, currentSizes, vm.playheadUs.value, tap, size.width.toFloat(), size.height.toFloat())
                            when {
                                hit != null -> vm.select(Selection.OfOverlay(hit.id))
                                vm.selection.value is Selection.OfOverlay -> vm.select(Selection.None)
                                else -> vm.togglePlay()
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, rotation ->
                            // Screen pixels to canvas NDC: 2 units across, y pointing up.
                            vm.transformOnCanvas(
                                panX = 2f * pan.x / size.width,
                                panY = -2f * pan.y / size.height,
                                zoom = zoom,
                                rotation = -rotation,
                            )
                        }
                    },
            ) {
                val selected = (selection as? Selection.OfOverlay)?.let { s -> project.overlays.firstOrNull { it.id == s.id } }
                val box = selected?.let { sizes[it.id] }
                if (selected != null && box != null && playhead.value in selected.startUs..selected.endUs) {
                    val k = min(size.width, size.height) / OVERLAY_REFERENCE_SIDE
                    // The frame follows the layer's keyframes, so it stays around what is seen.
                    val pose = selected.poseAt(playhead.value - selected.startUs)
                    val w = box.width * pose.scale * k
                    val h = box.height * pose.scale * k
                    val centre = Offset((pose.x + 1f) / 2f * size.width, (1f - pose.y) / 2f * size.height)
                    rotate(degrees = -pose.rotation, pivot = centre) {
                        drawRoundRect(
                            color = Palette.Text,
                            topLeft = Offset(centre.x - w / 2, centre.y - h / 2),
                            size = Size(w, h),
                            cornerRadius = CornerRadius(6.dp.toPx()),
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                        val r = 4.dp.toPx()
                        for (dx in listOf(-1, 1)) for (dy in listOf(-1, 1)) {
                            drawCircle(Palette.Text, r, Offset(centre.x + dx * w / 2, centre.y + dy * h / 2))
                        }
                    }
                } else if (selection is Selection.OfClip) {
                    drawRect(Palette.Text.copy(alpha = 0.7f), style = Stroke(width = 1.5.dp.toPx()))
                }
            }

            // Where the chosen app will put its own buttons and captions over the video.
            val guideName by vm.guide.collectAsState()
            val guide = remember(guideName) { Guide.entries.firstOrNull { it.name == guideName } }
            val zone = guide?.zone
            if (zone != null && project.ratio == AspectRatio.R9_16) SafeZoneOverlay(zone, guide.label)

            TrimFrame(vm)
        }
    }
}

/** Shades the edges that a platform's interface covers and outlines what stays clear. */
@Composable
private fun SafeZoneOverlay(zone: SafeZone, label: String) {
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val left = zone.left * size.width
            val right = size.width - zone.right * size.width
            val top = zone.top * size.height
            val bottom = size.height - zone.bottom * size.height
            val shade = Color.Black.copy(alpha = 0.38f)
            drawRect(shade, Offset.Zero, Size(size.width, top))
            drawRect(shade, Offset(0f, bottom), Size(size.width, size.height - bottom))
            drawRect(shade, Offset(0f, top), Size(left, bottom - top))
            drawRect(shade, Offset(right, top), Size(size.width - right, bottom - top))
            drawRect(
                color = Color.White.copy(alpha = 0.85f),
                topLeft = Offset(left, top),
                size = Size(right - left, bottom - top),
                style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
            )
        }
        Text(
            "$label safe area",
            color = Color.White.copy(alpha = 0.9f), fontSize = 10.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp),
        )
    }
}

/**
 * While a trim handle is being dragged, shows the frame the cut will land on. The player can't
 * keep up with a moving handle (every change rebuilds it), but grabbing single frames can.
 */
@Composable
private fun TrimFrame(vm: EditorViewModel) {
    val trim by vm.trimPreview.collectAsState()
    val thumbnails = LocalContext.current.cuts.thumbnails
    val frame by produceState<ImageBitmap?>(null) {
        // A state flow only ever hands over its newest value, so requests that arrive while a
        // frame is being decoded are skipped, not queued.
        vm.trimPreview.collect { request ->
            value = if (request == null) null
            else thumbnails.exactFrame(request.uri, request.sourceUs, maxSide = 640)?.asImageBitmap() ?: value
        }
    }
    val shown = frame
    val now = trim
    if (now != null && shown != null) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Image(shown, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            Text(
                (if (now.atStart) "Starts at " else "Ends at ") + formatTime(now.sourceUs),
                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)
                    .clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}

/** Topmost overlay under [tap], taking its rotation into account. */
private fun hitTest(
    project: Project,
    sizes: Map<String, PixelSize>,
    timeUs: Long,
    tap: Offset,
    width: Float,
    height: Float,
): Overlay? {
    val k = min(width, height) / OVERLAY_REFERENCE_SIDE
    return project.overlays
        .filter { timeUs >= it.startUs && timeUs <= it.endUs }
        .sortedByDescending { it.lane }
        .firstOrNull { overlay ->
            val box = sizes[overlay.id] ?: return@firstOrNull false
            val pose = overlay.poseAt(timeUs - overlay.startUs)
            val cx = (pose.x + 1f) / 2f * width
            val cy = (1f - pose.y) / 2f * height
            // Rotate the tap into the overlay's own axes, then it is a plain rectangle test.
            val angle = Math.toRadians(pose.rotation.toDouble())
            val dx = tap.x - cx
            val dy = tap.y - cy
            val localX = (dx * cos(angle) - dy * sin(angle)).toFloat()
            val localY = (dx * sin(angle) + dy * cos(angle)).toFloat()
            val halfW = box.width * pose.scale * k / 2f + 12f
            val halfH = box.height * pose.scale * k / 2f + 12f
            abs(localX) <= halfW && abs(localY) <= halfH
        }
}

@Composable
private fun EmptyCanvas(onAddMedia: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(
            Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(Palette.Accent)
                .pointerInput(Unit) { detectTapGestures { onAddMedia() } },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Add clips", tint = Palette.OnAccent, modifier = Modifier.size(34.dp))
        }
        Text("Add videos or photos", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text("Pick as many as you like. You can reorder them later.", color = Palette.TextDim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 32.dp))
    }
}
