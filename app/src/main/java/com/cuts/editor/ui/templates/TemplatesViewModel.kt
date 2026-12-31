package com.cuts.editor.ui.templates

import android.app.Application
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cuts.editor.CutsApp
import com.cuts.editor.data.ProjectBundles
import com.cuts.editor.data.TemplateEntry
import com.cuts.editor.model.TemplateProblem
import com.cuts.editor.model.fill
import com.cuts.editor.model.newId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** What opening a file led to. */
sealed interface Opened {
    /** A template, now kept on this phone. */
    data class OfTemplate(val entry: TemplateEntry) : Opened

    /** A project file, waiting for a yes before its media is copied in. */
    data class ProjectFile(val uri: Uri) : Opened
}

class TemplatesViewModel(app: Application) : AndroidViewModel(app) {

    private val cuts = app as CutsApp

    private val _entries = MutableStateFlow<List<TemplateEntry>>(emptyList())
    val entries: StateFlow<List<TemplateEntry>> = _entries

    /** Words for the spinner while something slow is going on; null when nothing is. */
    private val _working = MutableStateFlow<String?>(null)
    val working: StateFlow<String?> = _working

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    private val _opened = MutableStateFlow<Opened?>(null)
    val opened: StateFlow<Opened?> = _opened

    private var copying: Job? = null

    init {
        viewModelScope.launch { cuts.templates.revision.collect { _entries.value = cuts.templates.list() } }
    }

    fun clearNotice() {
        _notice.value = null
    }

    /** Shows a line of news at the foot of the screen for a moment. */
    fun tell(text: String) {
        _notice.value = text
    }

    fun clearOpened() {
        _opened.value = null
    }

    /** Makes a project from [entry] and the picked [uris], and reports its id once it is on disk. */
    fun use(entry: TemplateEntry, uris: List<Uri>, onReady: (String) -> Unit) {
        if (uris.isEmpty() || _working.value != null) return
        viewModelScope.launch {
            _working.value = "Opening your clips"
            val id = newId()
            val wanted = entry.template.slots.size
            val clips = uris.take(wanted).mapNotNull { uri ->
                cuts.probe.keepAccess(uri)
                cuts.probe.visual(uri)?.let { it.copy(uri = cuts.importer.keep(uri, id)) }
            }
            if (clips.isEmpty()) {
                _notice.value = "Those files couldn't be opened"
                _working.value = null
                return@launch
            }
            val project = entry.template.fill(id, entry.template.name, clips, System.currentTimeMillis())
            cuts.store.save(project)
            project.clips.firstOrNull()?.let { first ->
                cuts.thumbnails.frame(first.uri, first.kind, 0, heightPx = 480)?.let { cuts.store.saveCover(id, it) }
            }
            _working.value = null
            if (clips.size < wanted) _notice.value = "Made with ${clips.size} of its $wanted shots"
            onReady(id)
        }
    }

    fun delete(id: String) {
        viewModelScope.launch { cuts.templates.delete(id) }
    }

    /** Opens a file someone picked or tapped: a template is kept and shown, a project file waits for a yes. */
    fun openFile(uri: Uri) {
        viewModelScope.launch {
            if (ProjectBundles.looksLikeBundle(getApplication(), uri)) {
                _opened.value = Opened.ProjectFile(uri)
                return@launch
            }
            try {
                val entry = cuts.templates.save(cuts.templates.read(uri))
                _opened.value = Opened.OfTemplate(entry)
                _notice.value = "Template added"
            } catch (e: TemplateProblem) {
                _notice.value = e.message
            }
        }
    }

    /** Copies a project file's media into the app and reports the new draft's id. */
    fun openProjectFile(uri: Uri, onReady: (String) -> Unit) {
        if (copying?.isActive == true) return
        copying = viewModelScope.launch {
            _working.value = "Copying the project in"
            try {
                val project = cuts.bundles.open(uri) { bytes -> _working.value = "Copying the project in · ${bytes / (1024 * 1024)} MB" }
                project.clips.firstOrNull()?.let { first ->
                    cuts.thumbnails.frame(first.uri, first.kind, if (first.isImage) 0 else first.trimStartUs, heightPx = 480)?.let { cuts.store.saveCover(project.id, it) }
                }
                _working.value = null
                onReady(project.id)
            } catch (e: CancellationException) {
                _working.value = null
                throw e
            } catch (e: TemplateProblem) {
                _working.value = null
                _notice.value = e.message
            }
        }
    }

    fun cancelCopy() {
        copying?.cancel()
    }

    /** Hands the template to another app as a file. */
    fun share(context: Context, entry: TemplateEntry) {
        viewModelScope.launch {
            val file = runCatching { cuts.templates.shareable(entry) }.getOrNull()
            if (file == null) {
                _notice.value = "Couldn't make the file to share"
                return@launch
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND)
                .setType("application/octet-stream")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, entry.template.name)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri(entry.template.name, uri)
            runCatching { context.startActivity(Intent.createChooser(send, "Share template").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { _notice.value = "No app here can take the file" }
        }
    }
}
