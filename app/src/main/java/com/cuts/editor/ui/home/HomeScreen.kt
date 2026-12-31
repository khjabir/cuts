package com.cuts.editor.ui.home

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cuts.editor.ui.common.open
import com.cuts.editor.ui.common.NO_PICKER
import com.cuts.editor.cuts
import com.cuts.editor.data.ProjectSummary
import com.cuts.editor.engine.export.ExportState
import com.cuts.editor.model.formatTime
import com.cuts.editor.ui.settings.shareText
import com.cuts.editor.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Drafts. One job on this screen: start a video or get back into one. */
@Composable
fun HomeScreen(onOpen: (String) -> Unit, onSettings: () -> Unit, onTemplates: () -> Unit = {}, vm: HomeViewModel = viewModel()) {
    val context = LocalContext.current
    val cuts = context.cuts
    val exportState by cuts.exports.state.collectAsStateWithLifecycle()
    val interrupted by cuts.exports.interrupted.collectAsStateWithLifecycle()
    val crash by cuts.crashLog.pending.collectAsStateWithLifecycle()
    val drafts by vm.drafts.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(2600)
            vm.clearNotice()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        vm.create(uris, onOpen)
    }
    val pick = { picker.open(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) { vm.tell(NO_PICKER) } }

    var renaming by remember { mutableStateOf<ProjectSummary?>(null) }
    var deleting by remember { mutableStateOf<ProjectSummary?>(null) }

    Box(Modifier.fillMaxSize().background(Palette.Ink).windowInsetsPadding(WindowInsets.safeDrawing)) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(156.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text("Cuts", color = Palette.Text, fontSize = 40.sp, fontWeight = FontWeight.Black, letterSpacing = (-1.5).sp)
                            Text("Shorts, Reels and Status. No watermark, no account.", color = Palette.TextDim, fontSize = 14.sp)
                        }
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Settings", onClick = onSettings),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = Palette.TextDim) }
                    }
                    when (val export = exportState) {
                        is ExportState.Running -> Banner(
                            text = "Exporting “${export.projectName}” · ${(export.fraction * 100).toInt()}%",
                            action = "Open", onAction = { onOpen(export.projectId) },
                        )
                        is ExportState.Done -> Banner(
                            text = "“${export.projectName}” is saved to your gallery.",
                            action = "Share", onAction = { onOpen(export.projectId) },
                            dismiss = cuts.exports::acknowledge,
                        )
                        is ExportState.Failed -> Banner(
                            text = "The export of “${export.projectName}” didn't finish.",
                            action = "Open", onAction = { onOpen(export.projectId) },
                            dismiss = cuts.exports::acknowledge,
                        )
                        ExportState.Idle -> interrupted?.let { pending ->
                            Banner(
                                text = "The export of “${pending.projectName}” was cut short. Open it to export again.",
                                action = "Open", onAction = { cuts.exports.dismissInterrupted(); onOpen(pending.projectId) },
                                dismiss = cuts.exports::dismissInterrupted,
                            )
                        }
                    }
                    crash?.let { report ->
                        Banner(
                            text = "Cuts closed unexpectedly last time. Sharing the report helps get it fixed.",
                            action = "Share report",
                            onAction = { shareText(context, "Cuts crash report", report); cuts.crashLog.dismiss() },
                            dismiss = cuts.crashLog::dismiss,
                        )
                    }
                    NewProjectButton(pick)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Palette.Surface)
                            .clickable(role = Role.Button, onClick = onTemplates)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Start from a template", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("Or open a template or project file", color = Palette.TextDim, fontSize = 12.sp)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Palette.TextDim)
                    }
                    if (drafts.isNotEmpty()) {
                        Text("Drafts", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            items(drafts, key = { it.id }) { draft ->
                DraftCard(
                    draft = draft,
                    onOpen = { onOpen(draft.id) },
                    onRename = { renaming = draft },
                    onDuplicate = { vm.duplicate(draft.id) },
                    onDelete = { deleting = draft },
                )
            }
            if (drafts.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "Your projects save themselves as you edit and show up here.",
                        color = Palette.TextFaint, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }

        if (importing) {
            Box(Modifier.fillMaxSize().background(Palette.Ink.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    CircularProgressIndicator(color = Palette.Text)
                    Text("Opening your clips", color = Palette.TextDim, fontSize = 13.sp)
                }
            }
        }
        notice?.let {
            Text(
                it, color = Palette.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp).clip(CircleShape).background(Palette.Text).padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }
    }

    renaming?.let { draft ->
        var name by remember(draft.id) { mutableStateOf(draft.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { vm.rename(draft.id, name); renaming = null }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel", color = Palette.TextDim) } },
        )
    }
    deleting?.let { draft ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this draft?") },
            text = { Text("\"${draft.name}\" will be removed. The videos and photos in your gallery are not touched.") },
            confirmButton = {
                TextButton(onClick = { vm.delete(draft.id); deleting = null }) { Text("Delete", color = Palette.Danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep", color = Palette.TextDim) } },
        )
    }
}

/** One line of news with something to do about it. */
@Composable
private fun Banner(text: String, action: String, onAction: () -> Unit, dismiss: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.Surface).padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Palette.Text, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
        Text(
            action,
            color = Palette.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 12.dp, vertical = 12.dp),
        )
        if (dismiss != null) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Dismiss", onClick = dismiss),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = Palette.TextDim, modifier = Modifier.size(18.dp)) }
        }
    }
}

@Composable
private fun NewProjectButton(onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(84.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Palette.Accent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(Palette.OnAccent), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Add, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(26.dp))
        }
        Column {
            Text("New project", color = Palette.OnAccent, fontSize = 19.sp, fontWeight = FontWeight.Black)
            Text("Pick videos and photos to start", color = Palette.OnAccent.copy(alpha = 0.72f), fontSize = 13.sp)
        }
    }
}

@Composable
private fun DraftCard(
    draft: ProjectSummary,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val cover by produceState<ImageBitmap?>(null, draft.cover?.path, draft.updatedAt) {
        value = draft.cover?.let { file ->
            withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }.getOrNull() }
        }
    }
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onOpen)) {
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 5f).clip(RoundedCornerShape(16.dp)).background(Palette.Surface)) {
            cover?.let {
                Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color(0xB3000000)),
                ),
            )
            Text(
                formatTime(draft.durationUs, tenths = false),
                color = Palette.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
            )
            Text(
                draft.ratioLabel,
                color = Palette.Text, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
            )
            Box(Modifier.align(Alignment.TopEnd)) {
                Box(
                    Modifier.padding(4.dp).size(36.dp).clip(CircleShape).background(Color(0x66000000))
                        .clickable(role = Role.Button, onClickLabel = "More") { menu = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.MoreVert, contentDescription = "More", tint = Palette.Text, modifier = Modifier.size(20.dp)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; onDuplicate() })
                    DropdownMenuItem(text = { Text("Delete", color = Palette.Danger) }, onClick = { menu = false; onDelete() })
                }
            }
        }
        Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) {
            Text(draft.name, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                "${draft.clipCount} ${if (draft.clipCount == 1) "clip" else "clips"} · ${
                    DateUtils.getRelativeTimeSpanString(draft.updatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                }",
                color = Palette.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
