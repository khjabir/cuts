package com.cuts.editor.ui.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cuts.editor.ui.common.open
import com.cuts.editor.ui.common.NO_PICKER
import com.cuts.editor.model.MediaRef
import com.cuts.editor.model.MediaUse
import com.cuts.editor.ui.theme.Palette

/**
 * Shown instead of the editor when files a draft was built from can no longer be opened, usually
 * because they were deleted from the gallery. The draft itself is intact: every cut, caption and
 * setting is still there, waiting for the footage. So the choice offered is to point each gap at
 * a file, or to drop the gaps and keep the rest.
 */
@Composable
fun MissingMediaScreen(missing: List<MediaRef>, vm: EditorViewModel, onClose: () -> Unit) {
    var target by remember { mutableStateOf<MediaRef?>(null) }
    val visualPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val ref = target
        if (uri != null && ref != null) vm.relink(ref, uri)
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val ref = target
        if (uri != null && ref != null) vm.relink(ref, uri)
    }
    fun find(ref: MediaRef) {
        target = ref
        when (ref.use) {
            MediaUse.VIDEO -> visualPicker.open(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) { vm.say(NO_PICKER) }
            MediaUse.PHOTO, MediaUse.IMAGE_LAYER ->
                visualPicker.open(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) { vm.say(NO_PICKER) }
            MediaUse.AUDIO -> audioPicker.open(arrayOf("audio/*", "video/*")) { vm.say(NO_PICKER) }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Ink)
            .pointerInput(Unit) { detectTapGestures { } }
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(36.dp))
        Icon(Icons.Rounded.BrokenImage, contentDescription = null, tint = Palette.Danger, modifier = Modifier.size(44.dp))
        Spacer(Modifier.height(14.dp))
        Text(
            if (missing.size == 1) "One file is missing" else "${missing.size} files are missing",
            color = Palette.Text, fontSize = 24.sp, fontWeight = FontWeight.Black,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "They were probably deleted or moved. Your edit is safe: find each file again, or remove what used it.",
            color = Palette.TextDim, fontSize = 14.sp, lineHeight = 20.sp,
        )
        Spacer(Modifier.height(18.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            missing.forEach { ref ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.Surface).padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(ref.label, color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(describe(ref), color = Palette.TextDim, fontSize = 12.sp)
                    }
                    Text(
                        "Find",
                        color = Palette.OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(CircleShape).background(Palette.Accent)
                            .clickable(role = Role.Button, onClickLabel = "Find ${ref.label}") { find(ref) }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { PlainButton("Back to drafts", onClose) }
            Box(Modifier.weight(1f)) { PlainButton(if (missing.size == 1) "Remove it" else "Remove them", vm::removeMissing, danger = true) }
        }
    }
}

private fun describe(ref: MediaRef): String {
    val what = when (ref.use) {
        MediaUse.VIDEO -> "Video"
        MediaUse.PHOTO -> "Photo"
        MediaUse.AUDIO -> "Sound"
        MediaUse.IMAGE_LAYER -> "Picture layer"
    }
    return if (ref.uses > 1) "$what · used ${ref.uses} times" else what
}

@Composable
private fun PlainButton(text: String, onClick: () -> Unit, danger: Boolean = false) {
    Box(
        Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(16.dp)).background(Palette.Surface)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (danger) Palette.Danger else Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}
