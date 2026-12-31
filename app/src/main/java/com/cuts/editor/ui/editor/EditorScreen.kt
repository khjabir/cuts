package com.cuts.editor.ui.editor

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cuts.editor.ui.common.open
import com.cuts.editor.ui.common.NO_PICKER
import com.cuts.editor.data.BundleFormat
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.Project
import com.cuts.editor.model.clip
import com.cuts.editor.model.indexOfClip
import com.cuts.editor.ui.common.ToolButton
import com.cuts.editor.ui.export.ExportSheet
import com.cuts.editor.ui.theme.Palette
import kotlinx.coroutines.delay

/**
 * The editor. Top to bottom: a slim bar, the canvas, transport, the timeline, and one row of
 * tools. The tool row is the only part that changes: it shows tools for whatever is selected, or
 * is replaced by a single tool's controls. Nothing is ever more than two taps away, and the
 * picture is never covered.
 */
@Composable
fun EditorScreen(projectId: String, onClose: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val vm: EditorViewModel = viewModel(
        key = "editor-$projectId",
        factory = viewModelFactory { initializer { EditorViewModel(app, projectId) } },
    )
    val project by vm.project.collectAsStateWithLifecycle()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val panel by vm.panel.collectAsStateWithLifecycle()
    val isPlaying by vm.isPlaying.collectAsStateWithLifecycle()
    val canUndo by vm.canUndo.collectAsStateWithLifecycle()
    val canRedo by vm.canRedo.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val reversing by vm.reversing.collectAsStateWithLifecycle()
    val exportUi by vm.exportUi.collectAsStateWithLifecycle()
    val missing by vm.missing.collectAsStateWithLifecycle()
    val proxyWork by vm.proxyWork.collectAsStateWithLifecycle()
    val playhead: State<Long> = vm.playheadUs.collectAsStateWithLifecycle()
    val bundling by vm.bundling.collectAsStateWithLifecycle()
    var namingTemplate by remember { mutableStateOf(false) }

    // ---- Things that need an Activity ----
    val context = LocalContext.current
    val projectFileSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let(vm::saveProjectFile)
    }
    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { vm.addMedia(it) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::addImageOverlay) }
    val videoSoundPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::addSoundFromVideo) }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::addMusic) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.openPanel(Panel.VOICE) else vm.say("Microphone access is needed to record a voice-over")
    }
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importSubtitles) }
    val secondLinePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importSecondLines) }
    val subtitleSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { uri -> uri?.let(vm::exportSubtitles) }
    val noPicker = { vm.say(NO_PICKER) }
    val addMedia = { mediaPicker.open(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo), noPicker) }
    val panelActions = remember {
        PanelActions(
            pickMusic = { musicPicker.open(arrayOf("audio/*"), noPicker) },
            pickVideoSound = { videoSoundPicker.open(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly), noPicker) },
            recordVoice = {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                if (granted) vm.openPanel(Panel.VOICE) else micPermission.launch(Manifest.permission.RECORD_AUDIO)
            },
            // Subtitle files go by several types, and many file apps give them none at all.
            openSubtitles = { asSecondLine ->
                (if (asSecondLine) secondLinePicker else subtitlePicker).open(arrayOf("application/x-subrip", "text/vtt", "text/plain", "application/octet-stream", "*/*"), noPicker)
            },
            saveSubtitles = { name -> subtitleSaver.open("${name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifBlank { "captions" }}.srt", noPicker) },
        )
    }

    // ---- Lifecycle ----
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onBackground() }
    val close = {
        vm.flush()
        onClose()
    }
    BackHandler {
        when {
            reversing != null -> vm.cancelReverse()
            exportUi != ExportUi.Hidden -> vm.closeExport()
            missing.isNotEmpty() -> close()
            panel != Panel.NONE -> vm.closePanel()
            selection != Selection.None -> vm.select(Selection.None)
            else -> close()
        }
    }
    // While playing, follow the player once per display frame.
    LaunchedEffect(isPlaying) {
        while (isPlaying) withFrameNanos { vm.tick() }
    }
    LaunchedEffect(message) {
        if (message != null) {
            delay(2400)
            vm.clearMessage()
        }
    }

    Box(Modifier.fillMaxSize().background(Palette.Ink)) {
        val current = project
        if (current == null) {
            if (loaded) MissingProject(onClose) else CircularProgressIndicator(Modifier.align(Alignment.Center), color = Palette.Text)
            return@Box
        }
        // While export covers the screen, the editor underneath must not be reachable by
        // TalkBack or switch access.
        val behindExport = if (exportUi != ExportUi.Hidden || missing.isNotEmpty()) Modifier.clearAndSetSemantics { } else Modifier
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).then(behindExport)) {
            TopBar(
                project = current,
                canUndo = canUndo,
                canRedo = canRedo,
                onClose = close,
                onUndo = vm::undo,
                onRedo = vm::redo,
                onCanvas = { vm.select(Selection.None); vm.openPanel(Panel.CANVAS) },
                onExport = vm::openExport,
                onSaveTemplate = { namingTemplate = true },
                onSaveProjectFile = { vm.flush(); projectFileSaver.open(BundleFormat.fileName(current.name), noPicker) },
            )
            PreviewPane(
                project = current,
                playhead = playhead,
                selection = selection,
                vm = vm,
                onAddMedia = addMedia,
                modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp),
            )
            Transport(current, playhead, isPlaying, vm::togglePlay)
            // The keyboard needs the room when text is being typed.
            // Choosing a language pack is a list to read, and gets the room too.
            if (panel != Panel.TEXT && panel != Panel.CAPTION_EDIT && panel != Panel.CAPTION_SETUP) {
                Timeline(
                    project = current,
                    playhead = playhead,
                    selection = selection,
                    vm = vm,
                    onAddMedia = addMedia,
                    onAddAudio = { vm.select(Selection.None); vm.openPanel(Panel.AUDIO) },
                    onAddText = { vm.addText() },
                    modifier = Modifier.height(if (panel == Panel.NONE) 190.dp else 150.dp),
                )
            }
            if (panel == Panel.NONE) {
                Toolbar(current, selection, vm, onPickOverlayImage = {
                    imagePicker.open(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly), noPicker)
                })
            } else {
                PanelHost(panel, current, selection, vm, panelActions)
            }
        }

        // A lighter copy of heavy footage is being made for the preview. Worth a word, because
        // until it is ready playback of that clip may stutter.
        val preparing = proxyWork
        if (preparing != null && current.clips.any { it.uri == preparing.sourceUri } && exportUi == ExportUi.Hidden && missing.isEmpty()) {
            Text(
                "Preparing smooth preview · ${(preparing.fraction * 100).toInt()}%",
                color = Palette.Text, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 64.dp).clip(CircleShape).background(Palette.Ink.copy(alpha = 0.72f)).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        if (missing.isNotEmpty()) MissingMediaScreen(missing, vm, onClose = close)

        if (busy) {
            Box(Modifier.fillMaxSize().background(Palette.Ink.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Palette.Text)
            }
        }

        // Writing a clip out backwards takes seconds, sometimes many. Nothing else can be
        // edited meanwhile, so say what is happening and offer a way out.
        val reversed = reversing
        if (reversed != null) {
            Column(
                Modifier.fillMaxSize().background(Palette.Ink.copy(alpha = 0.82f)).clickable(enabled = false) {},
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(progress = { reversed }, color = Palette.Accent, trackColor = Palette.SurfaceHigh)
                Spacer(Modifier.height(16.dp))
                Text("Reversing · ${(reversed * 100).toInt()}%", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("The clip is being written out backwards.", color = Palette.TextDim, fontSize = 12.sp)
                Spacer(Modifier.height(18.dp))
                Text(
                    "Cancel",
                    color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).background(Palette.SurfaceHigh)
                        .clickable(role = Role.Button, onClick = vm::cancelReverse).padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
        }

        if (exportUi != ExportUi.Hidden) ExportSheet(current, exportUi, vm)

        // Copying a project's media into one file can take minutes. Say so, and offer a way out.
        val copied = bundling
        if (copied != null) {
            Column(
                Modifier.fillMaxSize().background(Palette.Ink.copy(alpha = 0.82f)).clickable(enabled = false) {},
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(progress = { copied }, color = Palette.Accent, trackColor = Palette.SurfaceHigh)
                Spacer(Modifier.height(16.dp))
                Text("Saving the project file · ${(copied * 100).toInt()}%", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("The project and every clip in it are being copied into one file.", color = Palette.TextDim, fontSize = 12.sp)
                Spacer(Modifier.height(18.dp))
                Text(
                    "Cancel",
                    color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).background(Palette.SurfaceHigh)
                        .clickable(role = Role.Button, onClick = vm::cancelProjectFile).padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
        }

        if (namingTemplate) {
            var name by remember { mutableStateOf(current.name) }
            AlertDialog(
                onDismissRequest = { namingTemplate = false },
                title = { Text("Save as template") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true, label = { Text("Name") })
                        Text(
                            "Keeps the length of each shot, its moves, look and transitions, and the text. Your videos, photos and music are not included.",
                            color = Palette.TextDim, fontSize = 12.sp,
                        )
                    }
                },
                confirmButton = { TextButton(onClick = { vm.saveAsTemplate(name); namingTemplate = false }) { Text("Save") } },
                dismissButton = { TextButton(onClick = { namingTemplate = false }) { Text("Cancel", color = Palette.TextDim) } },
            )
        }

        // Last, so that a message is readable over whatever else is showing, the export screen
        // included.
        AnimatedVisibility(
            visible = message != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 60.dp),
        ) {
            Text(
                message.orEmpty(),
                color = Palette.Ink,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(CircleShape).background(Palette.Text).padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }
    }
}

@Composable
private fun MissingProject(onClose: () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("This draft couldn't be opened.", color = Palette.Text, fontSize = 15.sp)
        Spacer(Modifier.height(12.dp))
        Text(
            "Back to drafts",
            color = Palette.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(role = Role.Button, onClick = onClose).padding(12.dp),
        )
    }
}

@Composable
private fun TopBar(
    project: Project,
    canUndo: Boolean,
    canRedo: Boolean,
    onClose: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onCanvas: () -> Unit,
    onExport: () -> Unit,
    onSaveTemplate: () -> Unit,
    onSaveProjectFile: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BarIcon(Icons.Rounded.Close, "Close", onClose)
        Row(
            modifier = Modifier
                .padding(start = 2.dp)
                .clip(CircleShape)
                .background(Palette.Surface)
                .clickable(role = Role.Button, onClickLabel = "Canvas size", onClick = onCanvas)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Rounded.AspectRatio, contentDescription = null, tint = Palette.TextDim, modifier = Modifier.size(15.dp))
            Text(project.ratio.label, color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            project.name,
            color = Palette.TextDim,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
        )
        BarIcon(Icons.AutoMirrored.Rounded.Undo, "Undo", onUndo, enabled = canUndo)
        BarIcon(Icons.AutoMirrored.Rounded.Redo, "Redo", onRedo, enabled = canRedo)
        Box {
            BarIcon(Icons.Rounded.MoreVert, "More", { menu = true })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Save as template") }, onClick = { menu = false; onSaveTemplate() }, enabled = project.clips.isNotEmpty())
                DropdownMenuItem(text = { Text("Save project file") }, onClick = { menu = false; onSaveProjectFile() }, enabled = project.clips.isNotEmpty())
            }
        }
        Spacer(Modifier.width(4.dp))
        Text(
            "Export",
            color = Palette.OnAccent,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .padding(end = 8.dp)
                .clip(CircleShape)
                .background(Palette.Accent)
                .clickable(role = Role.Button, onClick = onExport)
                .padding(horizontal = 18.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun BarIcon(icon: ImageVector, description: String, onClick: () -> Unit, enabled: Boolean = true) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = description, onClick = onClick)
            .alpha(if (enabled) 1f else 0.3f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = Palette.Text, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Transport(project: Project, playhead: State<Long>, isPlaying: Boolean, onToggle: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(48.dp)) {
        TimeReadout(playhead, project, Modifier.align(Alignment.CenterStart).padding(start = 16.dp))
        Box(
            Modifier
                .align(Alignment.Center)
                .size(44.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = if (isPlaying) "Pause" else "Play", onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = Palette.Text,
                modifier = Modifier.size(30.dp),
            )
        }
    }
}

/** The one row of tools. What it offers depends entirely on what is selected. */
@Composable
private fun Toolbar(project: Project, selection: Selection, vm: EditorViewModel, onPickOverlayImage: () -> Unit) {
    val scroll = rememberScrollState()
    // New selection, new set of tools: start from the left again.
    LaunchedEffect(selection) { scroll.scrollTo(0) }
    Box(Modifier.fillMaxWidth().height(74.dp).background(Palette.Surface)) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .horizontalScroll(scroll)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val hasClips = project.clips.isNotEmpty()
        when (selection) {
            Selection.None -> {
                ToolButton(Icons.Rounded.ContentCut, "Edit", { vm.selectClipAtPlayhead() }, enabled = hasClips)
                ToolButton(Icons.Rounded.MusicNote, "Audio", { vm.openPanel(Panel.AUDIO) }, enabled = hasClips)
                ToolButton(Icons.Rounded.TextFields, "Text", { vm.addText() }, enabled = hasClips)
                ToolButton(Icons.Rounded.ClosedCaption, "Captions", { vm.openPanel(Panel.CAPTIONS) }, enabled = hasClips)
                ToolButton(Icons.Rounded.EmojiEmotions, "Stickers", { vm.openPanel(Panel.STICKER) }, enabled = hasClips)
                ToolButton(Icons.Rounded.Image, "Overlay", onPickOverlayImage, enabled = hasClips)
                ToolButton(Icons.Rounded.AutoAwesome, "Filters", { vm.selectClipAtPlayhead(Panel.FILTER) }, enabled = hasClips)
                ToolButton(Icons.Rounded.Tune, "Adjust", { vm.selectClipAtPlayhead(Panel.ADJUST) }, enabled = hasClips)
                ToolButton(Icons.Rounded.AspectRatio, "Canvas", { vm.openPanel(Panel.CANVAS) })
                ToolButton(Icons.Rounded.SwapHoriz, "Reorder", vm::openReorder, enabled = project.clips.size > 1)
                ToolButton(Icons.Rounded.Flag, "Cover", vm::toggleCover, enabled = hasClips)
            }
            is Selection.OfClip -> {
                val clip = project.clip(selection.id)
                val index = project.indexOfClip(selection.id)
                val video = clip?.isImage == false
                ToolButton(Icons.Rounded.ContentCut, "Split", vm::split)
                if (video) ToolButton(Icons.Rounded.Speed, "Speed", { vm.openPanel(Panel.SPEED) })
                if (video) ToolButton(Icons.AutoMirrored.Rounded.VolumeUp, "Volume", { vm.openPanel(Panel.VOLUME) })
                if (video) ToolButton(Icons.Rounded.Compress, "Cut pauses", vm::openPauses, enabled = clip.hasAudio && clip.reversedFrom == null)
                ToolButton(Icons.Rounded.AutoAwesome, "Filters", { vm.openPanel(Panel.FILTER) })
                ToolButton(Icons.Rounded.Tune, "Adjust", { vm.openPanel(Panel.ADJUST) })
                ToolButton(Icons.Rounded.OpenWith, "Position", { vm.openPanel(Panel.TRANSFORM) })
                ToolButton(Icons.Rounded.Timeline, "Keyframes", { vm.openPanel(Panel.KEYFRAMES) })
                ToolButton(Icons.Rounded.Animation, "Motion", { vm.openPanel(Panel.MOTION) })
                if (video) ToolButton(Icons.Rounded.ZoomIn, "Punch in", { vm.openPanel(Panel.PUNCH) })
                if (video) ToolButton(Icons.Rounded.AcUnit, "Freeze", vm::freezeFrame)
                if (video) ToolButton(Icons.Rounded.FastRewind, if (clip.reversedFrom != null) "Forwards" else "Reverse", vm::reverseSelected)
                if (video) ToolButton(Icons.Rounded.GraphicEq, "Detach audio", vm::extractAudio, enabled = clip.hasAudio)
                ToolButton(Icons.Rounded.ContentCopy, "Duplicate", vm::duplicateSelected)
                ToolButton(Icons.Rounded.SwapHoriz, "Reorder", vm::openReorder, enabled = project.clips.size > 1)
                ToolButton(Icons.Rounded.ChevronLeft, "Move left", { vm.moveSelectedClip(-1) }, enabled = index > 0)
                ToolButton(Icons.Rounded.ChevronRight, "Move right", { vm.moveSelectedClip(1) }, enabled = index in 0 until project.clips.lastIndex)
                ToolButton(Icons.Rounded.DeleteOutline, "Delete", vm::deleteSelected, tint = Palette.Danger)
            }
            is Selection.OfOverlay -> {
                val overlay = project.overlays.firstOrNull { it.id == selection.id }
                if (overlay?.content is OverlayContent.Text) ToolButton(Icons.Rounded.Edit, "Edit", { vm.openPanel(Panel.TEXT) })
                ToolButton(Icons.Rounded.Animation, "Animate", { vm.openPanel(Panel.LAYER) })
                ToolButton(Icons.Rounded.Timeline, "Keyframes", { vm.openPanel(Panel.KEYFRAMES) })
                ToolButton(Icons.Rounded.ContentCut, "Split", vm::split)
                ToolButton(Icons.Rounded.ContentCopy, "Duplicate", vm::duplicateSelected)
                ToolButton(Icons.Rounded.DeleteOutline, "Delete", vm::deleteSelected, tint = Palette.Danger)
            }
            is Selection.OfAudio -> {
                ToolButton(Icons.Rounded.ContentCut, "Split", vm::split)
                ToolButton(Icons.Rounded.GraphicEq, "Beats", { vm.openPanel(Panel.BEATS) })
                ToolButton(Icons.AutoMirrored.Rounded.VolumeUp, "Volume", { vm.openPanel(Panel.AUDIO_LEVEL) })
                ToolButton(Icons.Rounded.ContentCopy, "Duplicate", vm::duplicateSelected)
                ToolButton(Icons.Rounded.DeleteOutline, "Delete", vm::deleteSelected, tint = Palette.Danger)
            }
        }
    }
    // Fading edges say "there is more this way" without a scrollbar.
    if (scroll.canScrollForward) EdgeFade(toEnd = true, Modifier.align(Alignment.CenterEnd))
    if (scroll.canScrollBackward) EdgeFade(toEnd = false, Modifier.align(Alignment.CenterStart))
    }
}

@Composable
private fun EdgeFade(toEnd: Boolean, modifier: Modifier = Modifier) {
    val colors = if (toEnd) listOf(Color.Transparent, Palette.Surface) else listOf(Palette.Surface, Color.Transparent)
    Box(modifier.width(36.dp).fillMaxHeight().background(Brush.horizontalGradient(colors)))
}
