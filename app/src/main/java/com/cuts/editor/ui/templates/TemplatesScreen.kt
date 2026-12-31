package com.cuts.editor.ui.templates

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cuts.editor.ui.common.open
import com.cuts.editor.ui.common.NO_PICKER
import com.cuts.editor.data.TemplateEntry
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.Template
import com.cuts.editor.model.formatTime
import com.cuts.editor.ui.theme.Palette
import kotlinx.coroutines.delay

/**
 * Templates: the ones that come with the app, the ones the person saved, and the way in for a
 * template or project file from anywhere else. [openUri] is a file another app handed over;
 * [onOpened] is called once it has been taken, so that it is not opened a second time.
 */
@Composable
fun TemplatesScreen(
    openUri: Uri?,
    onBack: () -> Unit,
    onOpenProject: (String) -> Unit,
    onOpened: () -> Unit = {},
    vm: TemplatesViewModel = viewModel(),
) {
    val context = LocalContext.current
    val entries by vm.entries.collectAsStateWithLifecycle()
    val working by vm.working.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val opened by vm.opened.collectAsStateWithLifecycle()

    var showing by remember { mutableStateOf<TemplateEntry?>(null) }
    var picking by remember { mutableStateOf<TemplateEntry?>(null) }
    var deleting by remember { mutableStateOf<TemplateEntry?>(null) }

    LaunchedEffect(openUri) {
        if (openUri != null) {
            vm.openFile(openUri)
            onOpened()
        }
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(2800)
            vm.clearNotice()
        }
    }
    LaunchedEffect(opened) {
        (opened as? Opened.OfTemplate)?.let {
            showing = it.entry
            vm.clearOpened()
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)) { uris ->
        picking?.let { entry -> vm.use(entry, uris, onOpenProject) }
        picking = null
    }
    val onePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        picking?.let { entry -> if (uri != null) vm.use(entry, listOf(uri), onOpenProject) }
        picking = null
    }
    // Template and project files have no type any file app agrees on, so nothing is filtered out.
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::openFile) }

    Box(Modifier.fillMaxSize().background(Palette.Ink).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val own = entries.filter { !it.starter }
        val starters = entries.filter { it.starter }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Back", onClick = onBack),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Palette.Text) }
                        Text("Templates", color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f).padding(start = 4.dp))
                        Text(
                            "Open a file",
                            color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(CircleShape).background(Palette.SurfaceHigh)
                                .clickable(role = Role.Button) { filePicker.open(arrayOf("*/*")) { vm.tell(NO_PICKER) } }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                        )
                    }
                    Text(
                        "A template is an edit with the footage taken out: pick your own clips and it does the cutting, the moves and the text. Templates are small files. Send one to anyone with Cuts.",
                        color = Palette.TextDim, fontSize = 13.sp,
                    )
                }
            }
            if (own.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Yours") }
                items(own, key = { it.id }) { entry -> TemplateCard(entry.template) { showing = entry } }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Comes with Cuts") }
            items(starters, key = { it.id }) { entry -> TemplateCard(entry.template) { showing = entry } }
        }

        working?.let { words ->
            Box(Modifier.fillMaxSize().background(Palette.Ink.copy(alpha = 0.8f)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    CircularProgressIndicator(color = Palette.Text)
                    Text(words, color = Palette.TextDim, fontSize = 13.sp)
                    if (words.startsWith("Copying")) {
                        Text(
                            "Cancel",
                            color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(CircleShape).background(Palette.SurfaceHigh)
                                .clickable(role = Role.Button, onClick = vm::cancelCopy).padding(horizontal = 22.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
        notice?.let {
            Text(
                it, color = Palette.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = 28.dp)
                    .clip(RoundedCornerShape(18.dp)).background(Palette.Text).padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }
    }

    showing?.let { entry ->
        val template = entry.template
        val shots = template.slots.size
        AlertDialog(
            onDismissRequest = { showing = null },
            title = { Text(template.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (template.note.isNotBlank()) Text(template.note)
                    Text(
                        "${shotCount(shots)} · ${formatTime(template.durationUs, tenths = false)} · ${template.ratio.label}",
                        color = Palette.TextDim, fontSize = 13.sp,
                    )
                    Text(
                        if (shots == 1) "Pick one video or photo." else "Pick up to $shots videos or photos, in the order they should appear.",
                        color = Palette.TextDim, fontSize = 13.sp,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    picking = entry
                    showing = null
                    val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    if (shots == 1) onePicker.open(request) { vm.tell(NO_PICKER) } else mediaPicker.open(request) { vm.tell(NO_PICKER) }
                }) { Text("Use template") }
            },
            dismissButton = {
                Row {
                    if (!entry.starter) TextButton(onClick = { deleting = entry; showing = null }) { Text("Delete", color = Palette.Danger) }
                    TextButton(onClick = { vm.share(context, entry); showing = null }) { Text("Share", color = Palette.TextDim) }
                }
            },
        )
    }
    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this template?") },
            text = { Text("\"${entry.template.name}\" will be removed from your templates. Projects made from it are not touched.") },
            confirmButton = { TextButton(onClick = { vm.delete(entry.id); deleting = null }) { Text("Delete", color = Palette.Danger) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep", color = Palette.TextDim) } },
        )
    }
    (opened as? Opened.ProjectFile)?.let { file ->
        AlertDialog(
            onDismissRequest = vm::clearOpened,
            title = { Text("Open this project?") },
            text = { Text("It will be added to your drafts. Its videos, photos and sounds are copied into Cuts, which takes as much space as the file.") },
            confirmButton = { TextButton(onClick = { vm.clearOpened(); vm.openProjectFile(file.uri, onOpenProject) }) { Text("Open") } },
            dismissButton = { TextButton(onClick = vm::clearOpened) { Text("Cancel", color = Palette.TextDim) } },
        )
    }
}

private const val MAX_PICK = 30

private fun shotCount(n: Int) = if (n == 1) "1 shot" else "$n shots"

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
}

/**
 * A template has no pictures to show, so its card draws what it does have: the shape of the
 * frame, the rhythm of its shots as bars, and its first line of text.
 */
@Composable
private fun TemplateCard(template: Template, onClick: () -> Unit) {
    val headline = remember(template) {
        template.layers.sortedBy { it.startUs }.firstNotNullOfOrNull { (it.content as? OverlayContent.Text)?.shown?.lineSequence()?.firstOrNull() }.orEmpty()
    }
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(4f / 5f).clip(RoundedCornerShape(16.dp)).background(Palette.Surface),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.fillMaxSize(0.78f).aspectRatio(template.ratio.value, matchHeightConstraintsFirst = template.ratio.value < 0.8f)
                    .clip(RoundedCornerShape(8.dp)).background(Palette.SurfaceHigh),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    headline, color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp),
                )
                // The rhythm: one bar per shot, as wide as the shot is long.
                Canvas(Modifier.fillMaxWidth().height(10.dp).align(Alignment.BottomCenter).padding(horizontal = 6.dp).padding(bottom = 5.dp)) {
                    val total = template.durationUs.coerceAtLeast(1).toFloat()
                    val gap = 2.dp.toPx()
                    var x = 0f
                    for (slot in template.slots) {
                        val w = slot.durationUs / total * size.width
                        drawRoundRect(
                            Color.White.copy(alpha = 0.85f), topLeft = Offset(x, 0f), size = Size((w - gap).coerceAtLeast(1f), size.height),
                            cornerRadius = CornerRadius(2.dp.toPx()),
                        )
                        x += w
                    }
                }
            }
        }
        Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) {
            Text(template.name, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                "${shotCount(template.slots.size)} · ${formatTime(template.durationUs, tenths = false)} · ${template.ratio.label}",
                color = Palette.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
