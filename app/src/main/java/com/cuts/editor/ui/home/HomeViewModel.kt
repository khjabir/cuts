package com.cuts.editor.ui.home

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cuts.editor.CutsApp
import com.cuts.editor.data.ProjectSummary
import com.cuts.editor.model.addClips
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val cuts = app as CutsApp

    private val _drafts = MutableStateFlow<List<ProjectSummary>>(emptyList())
    val drafts: StateFlow<List<ProjectSummary>> = _drafts

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    init {
        // Re-read the list whenever a draft is saved, renamed or deleted anywhere in the app.
        viewModelScope.launch { cuts.store.revision.collect { _drafts.value = cuts.store.list() } }
    }

    fun refresh() {
        viewModelScope.launch { _drafts.value = cuts.store.list() }
    }

    /** Creates a project from picked media and reports its id once it is safely on disk. */
    fun create(uris: List<Uri>, onReady: (String) -> Unit) {
        if (uris.isEmpty() || _importing.value) return
        viewModelScope.launch {
            _importing.value = true
            val name = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date())
            val blank = cuts.store.newProject(name)
            val clips = uris.mapNotNull { uri ->
                cuts.probe.keepAccess(uri)
                cuts.probe.visual(uri)?.let { it.copy(uri = cuts.importer.keep(uri, blank.id)) }
            }
            Log.i("Cuts", "Import: ${clips.size} of ${uris.size} items opened")
            if (clips.isEmpty()) {
                _notice.value = "Those files couldn't be opened"
                _importing.value = false
                return@launch
            }
            val project = blank.addClips(clips)
            cuts.store.save(project)
            val first = clips.first()
            cuts.thumbnails.frame(first.uri, first.kind, 0, heightPx = 480)?.let { cuts.store.saveCover(project.id, it) }
            _importing.value = false
            onReady(project.id)
        }
    }

    fun delete(id: String) {
        viewModelScope.launch { cuts.store.delete(id) }
    }

    fun duplicate(id: String) {
        viewModelScope.launch { cuts.store.duplicate(id) }
    }

    fun rename(id: String, name: String) {
        viewModelScope.launch { cuts.store.rename(id, name) }
    }

    fun clearNotice() {
        _notice.value = null
    }

    /** Shows a line of news at the foot of the screen for a moment. */
    fun tell(text: String) {
        _notice.value = text
    }
}
