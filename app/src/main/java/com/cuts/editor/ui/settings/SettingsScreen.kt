package com.cuts.editor.ui.settings

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cuts.editor.BuildConfig
import com.cuts.editor.cuts
import com.cuts.editor.data.Diagnostics
import com.cuts.editor.engine.export.formatBytes
import com.cuts.editor.engine.speech.DownloadState
import com.cuts.editor.engine.speech.SpeechCatalogue
import com.cuts.editor.ui.theme.Palette
import kotlinx.coroutines.launch

/** Sends [text] through the Android share sheet. The person picks where it goes, if anywhere. */
fun shareText(context: Context, subject: String, text: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, subject)
        .putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, subject).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private data class StorageUse(val drafts: Long, val previewCopies: Long, val free: Long)

/** The handful of things that are about the app and not about a video. */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val cuts = context.cuts
    val scope = rememberCoroutineScope()
    val copyOnImport by cuts.settings.copyOnImport.collectAsStateWithLifecycle()
    var storageVersion by remember { mutableIntStateOf(0) }
    val storage by produceState<StorageUse?>(null, storageVersion) {
        value = StorageUse(cuts.store.sizeBytes(), cuts.proxies.sizeBytes(), cuts.filesDir.usableSpace)
    }

    Column(Modifier.fillMaxSize().background(Palette.Ink).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Back", onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Palette.Text) }
            Text("Settings", color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp))
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Heading("Importing")
            Card {
                Row(
                    Modifier.fillMaxWidth().toggleable(copyOnImport, role = Role.Switch, onValueChange = cuts.settings::setCopyOnImport).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Keep a copy of what I import", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Drafts keep working after the originals are deleted from the gallery. Takes as much storage again as the footage, and importing is slower.",
                            color = Palette.TextDim, fontSize = 13.sp, lineHeight = 18.sp,
                        )
                    }
                    Switch(
                        checked = copyOnImport,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(checkedTrackColor = Palette.Accent, checkedThumbColor = Palette.OnAccent),
                    )
                }
            }

            Heading("Storage")
            Card {
                Column(Modifier.padding(vertical = 6.dp)) {
                    Line("Drafts", storage?.let { formatBytes(it.drafts) } ?: "…")
                    Line(
                        "Preview copies",
                        storage?.let { if (it.previewCopies == 0L) "None" else formatBytes(it.previewCopies) } ?: "…",
                        hint = "Small stand-ins that keep the preview of heavy footage smooth. Safe to clear; they are made again when needed.",
                        action = if ((storage?.previewCopies ?: 0L) > 0L) "Clear" else null,
                        onAction = { scope.launch { cuts.proxies.clear(); storageVersion++ } },
                    )
                    Line("Free on this phone", storage?.let { formatBytes(it.free) } ?: "…")
                }
            }

            Heading("Language packs for captions")
            Card {
                val installed by cuts.packs.installed.collectAsStateWithLifecycle()
                val download by cuts.downloads.state.collectAsStateWithLifecycle()
                Column(Modifier.padding(vertical = 6.dp)) {
                    // Only what is on the phone, or on its way. The full list, by language, is
                    // where captions are made.
                    val shown = SpeechCatalogue.packs.filter { it.id in installed || (download as? DownloadState.Running)?.packId == it.id }
                    if (shown.isEmpty()) {
                        Text(
                            "None yet. Choose one when you make captions: Captions, then Auto captions.",
                            color = Palette.TextDim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                    shown.forEach { pack ->
                        val running = (download as? DownloadState.Running)?.takeIf { it.packId == pack.id }
                        Line(
                            pack.title,
                            if (running != null) "${(running.fraction * 100).toInt()}%" else formatBytes(pack.bytes),
                            hint = "${pack.credit}. ${pack.licence} licence.",
                            action = if (running != null) "Cancel" else "Delete",
                            onAction = {
                                if (running != null) cuts.downloads.cancel()
                                else if (!cuts.captioner.isRunning) { cuts.packs.delete(pack); storageVersion++ }
                            },
                        )
                    }
                    (download as? DownloadState.Failed)?.let { failed ->
                        Text(failed.message, color = Palette.Danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    }
                    Text(
                        "Downloading a pack is the only thing Cuts uses the internet for. It asks huggingface.co for the pack's files and nothing else; no video, sound or text from your projects is ever sent anywhere.",
                        color = Palette.TextFaint, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            Heading("When something goes wrong")
            Card {
                Column(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) {
                        scope.launch { shareText(context, "Cuts diagnostics", Diagnostics.report(cuts)) }
                    }.padding(16.dp),
                ) {
                    Text("Share a diagnostics report", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Phone model, video codecs, recent export speeds and the last crash, as text you can read before sending. Nothing about your videos.",
                        color = Palette.TextDim, fontSize = 13.sp, lineHeight = 18.sp,
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                "Cuts ${BuildConfig.VERSION_NAME} · no account, no ads, nothing uploaded",
                color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, color = Palette.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp, start = 4.dp))
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.Surface)) { content() }
}

@Composable
private fun Line(label: String, value: String, hint: String? = null, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Palette.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text(value, color = Palette.TextDim, fontSize = 14.sp)
            if (action != null) {
                Text(
                    action,
                    color = Palette.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 8.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }
        if (hint != null) Text(hint, color = Palette.TextFaint, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
    }
}
