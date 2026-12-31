package com.cuts.editor.ui.export

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.cuts.editor.cuts
import com.cuts.editor.engine.export.CheckLine
import com.cuts.editor.engine.export.Codec
import com.cuts.editor.engine.export.CustomSettings
import com.cuts.editor.engine.export.Destination
import com.cuts.editor.engine.export.ExportPlan
import com.cuts.editor.engine.export.ExportStats
import com.cuts.editor.engine.export.Quality
import com.cuts.editor.engine.export.Share
import com.cuts.editor.engine.export.formatBytes
import com.cuts.editor.model.Project
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.formatTime
import com.cuts.editor.ui.common.Pill
import com.cuts.editor.ui.editor.EditorViewModel
import com.cuts.editor.ui.editor.ExportUi
import com.cuts.editor.ui.theme.Palette
import kotlin.math.roundToInt

/**
 * Export, as a full-screen step: pick where the video is going, watch it render, send it there.
 * Choosing by destination instead of by codec settings is the point: the app knows what each
 * platform does to an upload, the person exporting shouldn't have to.
 */
@Composable
fun ExportSheet(project: Project, state: ExportUi, vm: EditorViewModel) {
    val running = state is ExportUi.Running
    val view = LocalView.current
    DisposableEffect(running) {
        // A locked screen suspends the encoder on many phones.
        view.keepScreenOn = running
        onDispose { view.keepScreenOn = false }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Ink)
            .pointerInput(Unit) { detectTapGestures { } }
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!running) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Close", onClick = vm::closeExport),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Palette.Text) }
            } else Spacer(Modifier.width(16.dp))
            Text("Export", color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp))
            Spacer(Modifier.weight(1f))
            Text(formatTime(project.durationUs), color = Palette.TextDim, fontSize = 13.sp, modifier = Modifier.padding(end = 16.dp))
        }
        when (state) {
            ExportUi.Hidden -> Unit
            ExportUi.Choosing -> Choosing(vm)
            is ExportUi.Running -> Running(state, vm)
            is ExportUi.Done -> Done(state, vm)
            is ExportUi.Failed -> Failed(state, vm)
        }
    }
}

private fun Destination.icon(): ImageVector = when (this) {
    Destination.INSTAGRAM_REELS -> Icons.Rounded.Movie
    Destination.YOUTUBE_SHORTS -> Icons.Rounded.PlayCircle
    Destination.WHATSAPP_STATUS -> Icons.Rounded.DonutLarge
    Destination.WHATSAPP_CHAT -> Icons.AutoMirrored.Rounded.Chat
    Destination.TIKTOK -> Icons.Rounded.MusicNote
    Destination.CUSTOM -> Icons.Rounded.Tune
}

@Composable
private fun Choosing(vm: EditorViewModel) {
    var destination by rememberSaveable { mutableStateOf(Destination.INSTAGRAM_REELS) }
    var custom by remember { mutableStateOf(CustomSettings()) }
    val plan = vm.planFor(destination, custom)

    // The export carries on in the background, and the notification is how it says it is done.
    // Android asks at most twice, so the question is put once, at the first export; the export
    // starts whatever the answer.
    val context = LocalContext.current
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.startExport(destination, custom)
    }
    val export = {
        val settings = context.cuts.settings
        val needsAsking = Build.VERSION.SDK_INT >= 33 && !settings.askedForNotifications &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsAsking) {
            settings.askedForNotifications = true
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            vm.startExport(destination, custom)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Where is it going?", color = Palette.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
            Destination.entries.forEach { d ->
                DestinationCard(
                    destination = d,
                    selected = d == destination,
                    plan = if (d == destination) plan else null,
                    custom = custom,
                    onCustom = { custom = it },
                    onSelect = { destination = d },
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        if (plan != null) {
            Column(Modifier.fillMaxWidth().background(Palette.Ink).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton(
                    text = if (plan.parts.size > 1) "Export ${plan.parts.size} parts · about ${formatBytes(plan.estimatedBytes)}"
                    else "Export · about ${formatBytes(plan.estimatedBytes)}",
                    onClick = export,
                )
                Text(
                    "No watermark. Saved to Movies/Cuts.",
                    color = Palette.TextFaint, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun DestinationCard(
    destination: Destination,
    selected: Boolean,
    plan: ExportPlan?,
    custom: CustomSettings,
    onCustom: (CustomSettings) -> Unit,
    onSelect: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Palette.SurfaceHigh else Palette.Surface)
            .border(1.5.dp, if (selected) Palette.Accent else Color.Transparent, RoundedCornerShape(16.dp))
            .clickable(role = Role.RadioButton, onClick = onSelect)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(destination.icon(), contentDescription = null, tint = if (selected) Palette.Accent else Palette.TextDim, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(destination.title, color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(destination.tagline, color = Palette.TextDim, fontSize = 12.sp)
            }
        }
        if (selected && plan != null) {
            if (destination == Destination.CUSTOM) CustomControls(custom, onCustom)
            Text(plan.summary, color = Palette.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            plan.warnings.forEach { warning ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = Palette.LaneText, modifier = Modifier.size(16.dp))
                    Text(warning, color = Palette.LaneText, fontSize = 12.sp)
                }
            }
            Text(destination.tip, color = Palette.TextDim, fontSize = 12.sp)
        }
    }
}

@Composable
private fun CustomControls(custom: CustomSettings, onChange: (CustomSettings) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceRow("Resolution") {
            CustomSettings.RESOLUTIONS.forEach { r ->
                Pill(if (r == 2160) "4K" else "${r}p", custom.shortSide == r, { onChange(custom.copy(shortSide = r)) })
            }
        }
        ChoiceRow("Frame rate") {
            CustomSettings.FRAME_RATES.forEach { f -> Pill("$f", custom.frameRate == f, { onChange(custom.copy(frameRate = f)) }) }
        }
        ChoiceRow("Codec") {
            Codec.entries.forEach { c -> Pill(c.label, custom.codec == c, { onChange(custom.copy(codec = c)) }) }
        }
        ChoiceRow("Quality") {
            Quality.entries.forEach { q -> Pill(q.label, custom.quality == q, { onChange(custom.copy(quality = q)) }) }
        }
    }
}

@Composable
private fun ChoiceRow(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Palette.TextDim, fontSize = 11.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

@Composable
private fun BigButton(text: String, onClick: () -> Unit, primary: Boolean = true) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (primary) Palette.Accent else Palette.SurfaceHigh)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (primary) Palette.OnAccent else Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Running(state: ExportUi.Running, vm: EditorViewModel) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { state.fraction.coerceIn(0f, 1f) },
                modifier = Modifier.size(168.dp),
                color = Palette.Accent,
                trackColor = Palette.Surface,
                strokeWidth = 8.dp,
                strokeCap = StrokeCap.Round,
            )
            Text("${(state.fraction * 100).roundToInt()}%", color = Palette.Text, fontSize = 38.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.height(28.dp))
        Text(
            if (state.parts > 1) "Rendering part ${state.part + 1} of ${state.parts}" else "Rendering your video",
            color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "You can leave Cuts. The export carries on and a notification says when it's saved.",
            color = Palette.TextDim, fontSize = 13.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(36.dp))
        Text(
            "Cancel",
            color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(CircleShape).background(Palette.Surface).clickable(role = Role.Button, onClick = vm::cancelExport).padding(horizontal = 26.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun Done(state: ExportUi.Done, vm: EditorViewModel) {
    val context = LocalContext.current
    val uris = state.files.map { it.uri }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            if (state.files.size > 1) "${state.files.size} parts saved" else "Saved to your gallery",
            color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Movies/Cuts · ${formatBytes(state.files.sumOf { it.bytes })}",
            color = Palette.TextDim, fontSize = 13.sp,
        )
        state.stats?.let { stats ->
            Spacer(Modifier.height(4.dp))
            Text(describeSpeed(stats), color = Palette.TextFaint, fontSize = 12.sp)
        }
        if (state.checks.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            CheckList(state.destination, state.checks)
        }
        if (state.destination == Destination.WHATSAPP_STATUS && state.files.size > 1) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Post the parts in order. WhatsApp plays them back to back.",
                color = Palette.TextDim, fontSize = 13.sp, textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.weight(1f))
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.destination.packageName != null) {
                BigButton("Share to ${state.destination.title}", onClick = {
                    if (!Share.toApp(context, state.destination, uris)) {
                        vm.say("${state.destination.title.substringBefore(' ')} isn't installed")
                        Share.toAnywhere(context, uris)
                    }
                })
                BigButton("Share somewhere else", onClick = { Share.toAnywhere(context, uris) }, primary = false)
            } else {
                BigButton("Share", onClick = { Share.toAnywhere(context, uris) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { BigButton("Watch", onClick = { Share.open(context, uris.first()) }, primary = false) }
                Box(Modifier.weight(1f)) {
                    val saving by vm.savingCover.collectAsState()
                    BigButton(if (saving) "Saving…" else "Save cover", onClick = vm::saveCoverImage, primary = false)
                }
                Box(Modifier.weight(1f)) { BigButton("Done", onClick = vm::closeExport, primary = false) }
            }
        }
    }
}

/**
 * The finished file, read back and compared with what was asked for. People post straight from
 * here, so this is the last chance to learn that the phone quietly saved something else.
 */
@Composable
private fun CheckList(destination: Destination, checks: List<CheckLine>) {
    val allGood = checks.all { it.ok }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.Surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            if (allGood) "Checked for ${destination.title}" else "Checked for ${destination.title}: worth a look",
            color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        )
        checks.forEach { line ->
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    if (line.ok) Icons.Rounded.Check else Icons.Rounded.ErrorOutline,
                    contentDescription = if (line.ok) "OK" else "Problem",
                    tint = if (line.ok) Palette.Accent else Palette.Danger,
                    modifier = Modifier.padding(top = 1.dp).size(15.dp),
                )
                Text(line.text, color = if (line.ok) Palette.TextDim else Palette.Text, fontSize = 12.sp)
            }
        }
        // The file is right; whether the app it goes to keeps it that way is often a setting.
        if (destination != Destination.CUSTOM) {
            Text(destination.tip, color = Palette.TextFaint, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

/** "Rendered in 14 s · 2.1× real time": how fast this phone turned the edit into a file. */
internal fun describeSpeed(stats: ExportStats): String {
    val seconds = stats.wallMs / 1000f
    val took = if (seconds < 90) "${"%.0f".format(seconds.coerceAtLeast(1f))} s" else "${"%.1f".format(seconds / 60f)} min"
    // Below real time one decimal would round a slow phone down to "0.0×".
    val speed = if (stats.speed < 1f) "%.2f".format(stats.speed) else "%.1f".format(stats.speed)
    return "Rendered in $took · $speed× real time"
}

@Composable
private fun Failed(state: ExportUi.Failed, vm: EditorViewModel) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = Palette.Danger, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        Text("Export didn't finish", color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(state.message, color = Palette.TextDim, fontSize = 14.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        BigButton("Back to settings", onClick = vm::backToExportChoices, primary = false)
    }
}
