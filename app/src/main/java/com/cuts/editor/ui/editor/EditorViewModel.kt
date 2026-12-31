package com.cuts.editor.ui.editor

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cuts.editor.CutsApp
import com.cuts.editor.engine.PreviewEngine
import com.cuts.editor.engine.ProxyPolicy
import com.cuts.editor.engine.ProxyProgress
import com.cuts.editor.engine.ReverseException
import com.cuts.editor.engine.audio.BeatFinder
import com.cuts.editor.engine.audio.LoudnessMeter
import com.cuts.editor.engine.audio.VoiceRecorder
import com.cuts.editor.engine.export.CheckLine
import com.cuts.editor.engine.export.CoverSaver
import com.cuts.editor.engine.export.CustomSettings
import com.cuts.editor.engine.export.Destination
import com.cuts.editor.engine.export.ExportPlan
import com.cuts.editor.engine.export.ExportPlanner
import com.cuts.editor.engine.export.ExportService
import com.cuts.editor.engine.export.ExportState
import com.cuts.editor.engine.export.ExportStats
import com.cuts.editor.engine.export.ExportedFile
import com.cuts.editor.engine.export.Guide
import com.cuts.editor.engine.speech.CaptionOutcome
import com.cuts.editor.engine.speech.CaptionResult
import com.cuts.editor.engine.speech.DownloadState
import com.cuts.editor.engine.speech.SpeechPack
import com.cuts.editor.engine.speech.SpeechWork
import com.cuts.editor.model.Adjust
import com.cuts.editor.model.DEFAULT_PUNCH
import com.cuts.editor.model.Ease
import com.cuts.editor.model.Pose
import com.cuts.editor.model.SpeedShape
import com.cuts.editor.model.TemplateFiles
import com.cuts.editor.model.TemplateProblem
import com.cuts.editor.model.averageSpeed
import com.cuts.editor.model.clearSpeedCurve
import com.cuts.editor.model.hasSpeedCurve
import com.cuts.editor.model.jumpCutRuns
import com.cuts.editor.model.keyNear
import com.cuts.editor.model.keyTimeAt
import com.cuts.editor.model.lengthOf
import com.cuts.editor.model.localOfKey
import com.cuts.editor.model.pointNear
import com.cuts.editor.model.poseAt
import com.cuts.editor.model.punchInOnJumpCuts
import com.cuts.editor.model.punchInOnSentences
import com.cuts.editor.model.sentenceStarts
import com.cuts.editor.model.setSpeedPoint
import com.cuts.editor.model.setSpeedShape
import com.cuts.editor.model.toTemplate
import com.cuts.editor.model.trimEndForLength
import com.cuts.editor.model.trimStartForLength
import com.cuts.editor.model.volumeAt
import com.cuts.editor.model.withKeyAt
import com.cuts.editor.model.withKeyEase
import com.cuts.editor.model.withPose
import com.cuts.editor.model.withVolume
import com.cuts.editor.model.withoutKeyAt
import com.cuts.editor.model.withoutKeys
import com.cuts.editor.model.withoutPoint
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.AudioClip
import com.cuts.editor.model.AudioKind
import com.cuts.editor.model.CaptionStyle
import com.cuts.editor.model.Clip
import com.cuts.editor.model.Cue
import com.cuts.editor.model.CueSource
import com.cuts.editor.model.Filter
import com.cuts.editor.model.FreeCaption
import com.cuts.editor.model.MediaRef
import com.cuts.editor.model.MediaUse
import com.cuts.editor.model.Motion
import com.cuts.editor.model.Overlay
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.Project
import com.cuts.editor.model.SavedTextStyle
import com.cuts.editor.model.SilencePlan
import com.cuts.editor.model.Stretch
import com.cuts.editor.model.Transform
import com.cuts.editor.model.Transition
import com.cuts.editor.model.addAudio
import com.cuts.editor.model.addClips
import com.cuts.editor.model.addFreeCaption
import com.cuts.editor.model.addOverlay
import com.cuts.editor.model.audioClip
import com.cuts.editor.model.beatTimes
import com.cuts.editor.model.clip
import com.cuts.editor.model.clipAt
import com.cuts.editor.model.clipBoundaries
import com.cuts.editor.model.clipStartUs
import com.cuts.editor.model.coverSource
import com.cuts.editor.model.cues
import com.cuts.editor.model.deleteCue
import com.cuts.editor.model.duplicateAudio
import com.cuts.editor.model.duplicateClip
import com.cuts.editor.model.duplicateOverlay
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.extractAudio
import com.cuts.editor.model.formatSrt
import com.cuts.editor.model.formatTime
import com.cuts.editor.model.frozenStill
import com.cuts.editor.model.indexOfClip
import com.cuts.editor.model.insertFreeze
import com.cuts.editor.model.keepStretches
import com.cuts.editor.model.markBeat
import com.cuts.editor.model.mediaRefs
import com.cuts.editor.model.moveClip
import com.cuts.editor.model.newId
import com.cuts.editor.model.overlay
import com.cuts.editor.model.parseSubtitles
import com.cuts.editor.model.placeAudio
import com.cuts.editor.model.placeFreeCaption
import com.cuts.editor.model.placeOverlay
import com.cuts.editor.model.planSilenceCut
import com.cuts.editor.model.relinkAudio
import com.cuts.editor.model.relinkImageLayer
import com.cuts.editor.model.relinkVisual
import com.cuts.editor.model.removeAudio
import com.cuts.editor.model.removeClip
import com.cuts.editor.model.removeOverlay
import com.cuts.editor.model.reorderClips
import com.cuts.editor.model.reversedInto
import com.cuts.editor.model.setClipSpeed
import com.cuts.editor.model.setCueSecond
import com.cuts.editor.model.setCueText
import com.cuts.editor.model.snapSpan
import com.cuts.editor.model.snapTo
import com.cuts.editor.model.sourceUs
import com.cuts.editor.model.splitAudioAt
import com.cuts.editor.model.splitClipAt
import com.cuts.editor.model.splitOverlayAt
import com.cuts.editor.model.spokenSources
import com.cuts.editor.model.textStyle
import com.cuts.editor.model.trimClip
import com.cuts.editor.model.unreversed
import com.cuts.editor.model.updateAudio
import com.cuts.editor.model.updateClip
import com.cuts.editor.model.updateOverlay
import com.cuts.editor.model.withSecondLinesFrom
import com.cuts.editor.model.withTextStyle
import com.cuts.editor.model.withTranscript
import com.cuts.editor.model.withoutCaptions
import com.cuts.editor.model.withoutMedia
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

sealed interface Selection {
    data object None : Selection
    data class OfClip(val id: String) : Selection
    data class OfOverlay(val id: String) : Selection
    data class OfAudio(val id: String) : Selection
}

/** The tool panel shown in place of the toolbar. */
enum class Panel {
    NONE, SPEED, VOLUME, FILTER, ADJUST, TRANSFORM, MOTION, TRANSITION, CANVAS, KEYFRAMES, PUNCH,
    TEXT, LAYER, STICKER, AUDIO, VOICE, AUDIO_LEVEL, BEATS, REORDER,
    CAPTIONS, CAPTION_SETUP, CAPTION_EDIT, CAPTION_STYLE, PAUSES,
}

/** Where someone is talking in a clip, found by listening to it. Times are in the clip's own file. */
data class PauseMarks(val clipId: String, val going: List<Stretch>)

data class SpeechMap(val clipId: String, val uri: String, val fromUs: Long, val toUs: Long, val speech: List<Stretch>)

/** The frame under a trim handle while it is being dragged. */
data class TrimPreview(val uri: String, val sourceUs: Long, val atStart: Boolean)

sealed interface ExportUi {
    data object Hidden : ExportUi
    data object Choosing : ExportUi
    data class Running(val part: Int, val parts: Int, val fraction: Float) : ExportUi
    data class Done(
        val destination: Destination,
        val files: List<ExportedFile>,
        val stats: ExportStats? = null,
        val checks: List<CheckLine> = emptyList(),
        val parts: List<LongRange> = emptyList(),
        val coverUs: Long = 0,
    ) : ExportUi
    data class Failed(val message: String) : ExportUi
}

/**
 * Owns the open project, its undo history and the preview engine. Every change to the project
 * goes through [edit], which is the one place that records history, updates the preview and
 * schedules a save.
 */
class EditorViewModel(app: Application, private val projectId: String) : AndroidViewModel(app) {

    private val cuts = app as CutsApp
    val engine = PreviewEngine(app, cuts.compositions, ProxyPolicy.targetShortSide(cuts.tier)).apply {
        sourceOf = cuts.proxies::sourceOf
    }

    private val _project = MutableStateFlow<Project?>(null)
    val project: StateFlow<Project?> = _project

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded

    private val _selection = MutableStateFlow<Selection>(Selection.None)
    val selection: StateFlow<Selection> = _selection

    private val _panel = MutableStateFlow(Panel.NONE)
    val panel: StateFlow<Panel> = _panel

    /** Clip whose incoming transition the transition panel is editing. */
    private val _transitionClip = MutableStateFlow<String?>(null)
    val transitionClip: StateFlow<String?> = _transitionClip

    private val _playheadUs = MutableStateFlow(0L)
    val playheadUs: StateFlow<Long> = _playheadUs

    val isPlaying: StateFlow<Boolean> = engine.isPlaying

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording

    private val _exportUi = MutableStateFlow<ExportUi>(ExportUi.Hidden)
    val exportUi: StateFlow<ExportUi> = _exportUi

    /** Source files the project needs that can no longer be opened. The editor waits on these. */
    private val _missing = MutableStateFlow<List<MediaRef>>(emptyList())
    val missing: StateFlow<List<MediaRef>> = _missing

    /** A lighter preview copy being made for a heavy clip, if one is. */
    val proxyWork: StateFlow<ProxyProgress?> = cuts.proxies.working

    /** Name of the safe-zone guide drawn over the preview (see [Guide]); empty for none. */
    val guide: StateFlow<String> = cuts.settings.guide

    private val _trimPreview = MutableStateFlow<TrimPreview?>(null)
    val trimPreview: StateFlow<TrimPreview?> = _trimPreview

    private val _findingBeats = MutableStateFlow(false)
    val findingBeats: StateFlow<Boolean> = _findingBeats

    private val _savingCover = MutableStateFlow(false)
    val savingCover: StateFlow<Boolean> = _savingCover

    /** How far a clip being turned backwards has got, 0..1; null when none is. */
    private val _reversing = MutableStateFlow<Float?>(null)
    val reversing: StateFlow<Float?> = _reversing
    private var reverseJob: Job? = null

    /** Language packs on the phone, by id. */
    val installedPacks: StateFlow<Set<String>> = cuts.packs.installed
    val download: StateFlow<DownloadState> = cuts.downloads.state

    /** Progress of captions being made for this project; null when none are. */
    val captionWork: StateFlow<SpeechWork?> = cuts.captioner.work

    /** The caption open in the caption editor; null there means a new one is being typed. */
    private val _editingCue = MutableStateFlow<CueSource?>(null)
    val editingCue: StateFlow<CueSource?> = _editingCue

    /** Where the speech is in the clip the pauses panel is open on; null while still listening. */
    private val _speechMap = MutableStateFlow<SpeechMap?>(null)
    val speechMap: StateFlow<SpeechMap?> = _speechMap
    /** The parts of a clip that cutting its pauses would remove, for shading on the timeline. */
    private val _pauseMarks = MutableStateFlow<PauseMarks?>(null)
    val pauseMarks: StateFlow<PauseMarks?> = _pauseMarks
    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening
    private var listenJob: Job? = null

    private val undoStack = ArrayDeque<Project>()
    private val redoStack = ArrayDeque<Project>()
    private var lastEditKey: String? = null
    private var lastEditAt = 0L

    private var saveJob: Job? = null
    private var rebuildJob: Job? = null
    private var proxiesChanged = false
    private var coverKey: String? = null

    private val recorder = VoiceRecorder(app)
    private var recordingStartUs = 0L

    init {
        viewModelScope.launch {
            val loadedProject = cuts.store.load(projectId)
            _project.value = loadedProject
            if (loadedProject != null) _missing.value = findMissing(loadedProject)
            _loaded.value = true
            // If the app was killed mid-export, Android reopens it here, not on the drafts screen.
            if (cuts.exports.interrupted.value?.projectId == projectId) {
                cuts.exports.dismissInterrupted()
                say("The last export was cut short. Export again when you're ready.")
            }
            if (loadedProject != null) {
                if (_missing.value.isEmpty()) startPreview(loadedProject)
                if (cuts.store.hasCover(loadedProject.id)) coverKey = coverKeyOf(loadedProject)
                else refreshCover(loadedProject)
            }
        }
        // Exports belong to the app, not to this screen: one may already be running, or may have
        // finished while the editor was closed.
        viewModelScope.launch {
            cuts.exports.state.collect { state ->
                when (state) {
                    is ExportState.Running -> if (state.projectId == projectId) {
                        _exportUi.value = ExportUi.Running(state.part, state.parts, state.fraction)
                    }
                    is ExportState.Done -> if (state.projectId == projectId) {
                        _exportUi.value = ExportUi.Done(state.destination, state.files, state.stats, state.checks, state.parts, state.coverUs)
                    }
                    is ExportState.Failed -> if (state.projectId == projectId) {
                        _exportUi.value = ExportUi.Failed(state.message)
                    }
                    ExportState.Idle -> if (_exportUi.value is ExportUi.Running) _exportUi.value = ExportUi.Choosing
                }
            }
        }
        viewModelScope.launch {
            cuts.proxies.ready.drop(1).collect {
                proxiesChanged = true
                applyProxies()
            }
        }
        viewModelScope.launch {
            engine.isPlaying.drop(1).collect { playing ->
                if (playing) return@collect
                // The playhead follows the player once per screen frame, so the last reading can
                // be a frame old. Settle on where the player actually stopped: that is the frame
                // on screen, and the one a split should cut at.
                val duration = _project.value?.durationUs
                if (duration != null && engine.isLoaded) _playheadUs.value = min(engine.positionUs, duration)
                // A voice-over take ends when playback does.
                if (_recording.value) stopRecording()
                applyProxies()
            }
        }
        viewModelScope.launch {
            engine.error.collect { if (it != null) say("Preview problem: $it") }
        }
        // Captions are made by the app, not by this screen, so they may have finished while the
        // editor was closed. They are taken once the project is there to put them in.
        viewModelScope.launch {
            combine(cuts.captioner.outcome, _loaded) { outcome, ready -> outcome.takeIf { ready } }.collect { outcome ->
                if (outcome != null && outcome.projectId == projectId) takeCaptions(outcome)
            }
        }
        viewModelScope.launch {
            cuts.downloads.state.collect { state ->
                if (state is DownloadState.Failed) {
                    say(state.message)
                    cuts.downloads.acknowledge()
                }
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Editing core

    /**
     * Applies [block] to the project. Edits sharing a [key] that arrive in quick succession (a
     * slider being dragged, a pinch in progress) collapse into a single undo step.
     */
    fun edit(key: String? = null, block: (Project) -> Project?) {
        val current = _project.value ?: return
        val next = block(current) ?: return
        if (next == current) return
        val now = SystemClock.uptimeMillis()
        val continues = key != null && key == lastEditKey && now - lastEditAt < COALESCE_MS
        if (!continues) {
            undoStack.addLast(current)
            if (undoStack.size > MAX_UNDO) undoStack.removeFirst()
            redoStack.clear()
        }
        lastEditKey = key
        lastEditAt = now
        show(next.copy(updatedAt = System.currentTimeMillis()))
    }

    private fun show(project: Project) {
        _project.value = project
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
        if (_playheadUs.value > project.durationUs) _playheadUs.value = project.durationUs
        dropStaleSelection(project)
        syncEngine(project)
        scheduleSave()
    }

    private fun dropStaleSelection(project: Project) {
        val stale = when (val s = _selection.value) {
            Selection.None -> false
            is Selection.OfClip -> project.clip(s.id) == null
            is Selection.OfOverlay -> project.overlay(s.id) == null
            is Selection.OfAudio -> project.audioClip(s.id) == null
        }
        if (stale) {
            _selection.value = Selection.None
            _panel.value = Panel.NONE
        }
        _transitionClip.value?.let { if (project.clip(it) == null) _transitionClip.value = null }
    }

    /**
     * Live edits go to the preview immediately. Structural edits rebuild the player, so they are
     * held back briefly: dragging a trim handle produces dozens of them per second and only the
     * last one matters.
     */
    private fun syncEngine(project: Project) {
        if (_exportUi.value is ExportUi.Running || _missing.value.isNotEmpty()) return
        rebuildJob?.cancel()
        if (engine.canApplyLive(project)) {
            engine.setProject(project, _playheadUs.value)
        } else {
            rebuildJob = viewModelScope.launch {
                delay(REBUILD_DELAY_MS)
                engine.setProject(project, _playheadUs.value)
            }
        }
    }

    fun undo() {
        val current = _project.value ?: return
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(current)
        lastEditKey = null
        show(previous)
    }

    fun redo() {
        val current = _project.value ?: return
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(current)
        lastEditKey = null
        show(next)
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(SAVE_DELAY_MS)
            val project = _project.value ?: return@launch
            cuts.store.save(project)
            refreshCover(project)
        }
    }

    private fun coverKeyOf(project: Project): String? = project.coverSource()?.let { (clip, sourceUs) -> "${clip.uri}@$sourceUs" }

    /** The picture shown for this draft: the chosen cover frame, or else the first frame. */
    private suspend fun coverPicture(project: Project): Bitmap? {
        val (clip, sourceUs) = project.coverSource() ?: return null
        return if (project.coverUs != null && !clip.isImage) cuts.thumbnails.exactFrame(clip.uri, sourceUs, maxSide = 854)
        else cuts.thumbnails.frame(clip.uri, clip.kind, sourceUs, heightPx = 480)
    }

    private suspend fun refreshCover(project: Project) {
        val key = coverKeyOf(project) ?: return
        if (key == coverKey) return
        coverPicture(project)?.let {
            cuts.store.saveCover(project.id, it)
            coverKey = key
        }
    }

    /** Writes the project out right now. Called when leaving the editor. */
    fun flush() {
        saveJob?.cancel()
        val project = _project.value ?: return
        cuts.appScope.launch {
            cuts.store.save(project)
            if (coverKey == null || coverKeyOf(project) != coverKey) {
                coverPicture(project)?.let { cuts.store.saveCover(project.id, it) }
            }
        }
    }

    fun say(text: String) {
        _message.value = text
    }

    fun clearMessage() {
        _message.value = null
    }

    // -----------------------------------------------------------------------------------------
    // Playback

    fun togglePlay() {
        if (_project.value?.clips.isNullOrEmpty()) return
        if (engine.isPlaying.value) engine.pause() else engine.play()
    }

    fun pause() = engine.pause()

    /** Called once per display frame while playing, to keep the timeline under the playhead. */
    fun tick() {
        val duration = _project.value?.durationUs ?: return
        if (engine.isPlaying.value) _playheadUs.value = min(engine.positionUs, duration)
    }

    fun scrubStart() = engine.setScrubbing(true)

    fun scrubEnd() = engine.setScrubbing(false)

    fun seekTo(timeUs: Long) {
        val duration = _project.value?.durationUs ?: return
        val t = timeUs.coerceIn(0, duration)
        _playheadUs.value = t
        engine.seekTo(t)
    }

    fun scrubBy(deltaUs: Long) = seekTo(_playheadUs.value + deltaUs)

    fun onBackground() {
        engine.pause()
        if (_recording.value) stopRecording()
        flush()
    }

    // -----------------------------------------------------------------------------------------
    // Selection and panels

    fun select(selection: Selection) {
        if (_selection.value != selection) {
            _selection.value = selection
            _panel.value = Panel.NONE
        }
    }

    fun openPanel(panel: Panel) {
        _panel.value = panel
    }

    fun closePanel() {
        // The caption screens sit under the caption list, so leaving one goes back to it.
        _panel.value = when (_panel.value) {
            Panel.CAPTION_SETUP, Panel.CAPTION_STYLE, Panel.CAPTION_EDIT -> Panel.CAPTIONS
            else -> Panel.NONE
        }
        _editingCue.value = null
        _transitionClip.value = null
    }

    /** Selects the clip under the playhead; the entry point for the "Edit", "Filters"... buttons. */
    fun selectClipAtPlayhead(thenOpen: Panel = Panel.NONE): Boolean {
        val hit = _project.value?.clipAt(_playheadUs.value) ?: return false
        _selection.value = Selection.OfClip(hit.clip.id)
        _panel.value = thenOpen
        return true
    }

    val selectedClip: Clip? get() = (_selection.value as? Selection.OfClip)?.let { _project.value?.clip(it.id) }
    val selectedOverlay: Overlay? get() = (_selection.value as? Selection.OfOverlay)?.let { _project.value?.overlay(it.id) }
    val selectedAudio: AudioClip? get() = (_selection.value as? Selection.OfAudio)?.let { _project.value?.audioClip(it.id) }

    // -----------------------------------------------------------------------------------------
    // Media

    fun addMedia(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _busy.value = true
            val clips = uris.mapNotNull { uri ->
                cuts.probe.keepAccess(uri)
                cuts.probe.visual(uri)?.let { it.copy(uri = cuts.importer.keep(uri, projectId)) }
            }
            _busy.value = false
            if (clips.isEmpty()) {
                say("Couldn't open that media")
                return@launch
            }
            cuts.proxies.request(clips)
            if (clips.size < uris.size) say("${uris.size - clips.size} item(s) couldn't be opened")
            var insertAt = 0
            edit { project ->
                val hit = project.clipAt(_playheadUs.value)
                insertAt = if (hit == null) 0 else hit.index + 1
                project.addClips(clips, insertAt)
            }
            _project.value?.let { seekTo(it.clipStartUs(insertAt)) }
        }
    }

    fun addMusic(uri: Uri) = addAudioFrom(uri, AudioKind.MUSIC, "Music")

    fun addSoundFromVideo(uri: Uri) = addAudioFrom(uri, AudioKind.EXTRACTED, "Video sound")

    private fun addAudioFrom(uri: Uri, kind: AudioKind, fallbackName: String) {
        viewModelScope.launch {
            _busy.value = true
            cuts.probe.keepAccess(uri)
            val clip = cuts.probe.audio(uri, kind, _playheadUs.value, fallbackName)
                ?.let { it.copy(uri = cuts.importer.keep(uri, projectId)) }
            _busy.value = false
            if (clip == null) {
                say("No sound found in that file")
                return@launch
            }
            placeNewAudio(clip)
        }
    }

    private fun placeNewAudio(clip: AudioClip) {
        val project = _project.value ?: return
        val total = project.durationUs
        // Start at the playhead, and don't let the clip run past the end of the video.
        val start = clip.startUs.coerceIn(0, max(0, total - AudioClip.MIN_DURATION_US))
        val room = max(AudioClip.MIN_DURATION_US, total - start)
        val fitted = clip.copy(startUs = start, trimEndUs = min(clip.trimEndUs, clip.trimStartUs + room))
        var added = false
        edit { p -> p.addAudio(fitted)?.also { added = true } }
        if (added) {
            _selection.value = Selection.OfAudio(fitted.id)
            _panel.value = Panel.NONE
        } else {
            say("All audio lanes are busy here")
        }
    }

    // -----------------------------------------------------------------------------------------
    // Clip operations

    fun updateSelectedClip(key: String? = null, block: (Clip) -> Clip) {
        val id = (_selection.value as? Selection.OfClip)?.id ?: return
        edit(key) { it.updateClip(id, block) }
    }

    fun split() {
        val t = _playheadUs.value
        var done = false
        when (val s = _selection.value) {
            is Selection.OfOverlay -> edit { p -> p.splitOverlayAt(s.id, t)?.also { done = true } }
            is Selection.OfAudio -> edit { p -> p.splitAudioAt(s.id, t)?.also { done = true } }
            else -> edit { p -> p.splitClipAt(t)?.also { done = true } }
        }
        if (!done) say("Move the playhead inside the clip to split it")
    }

    fun deleteSelected() {
        when (val s = _selection.value) {
            Selection.None -> Unit
            is Selection.OfClip -> edit { it.removeClip(s.id) }
            is Selection.OfOverlay -> edit { it.removeOverlay(s.id) }
            is Selection.OfAudio -> edit { it.removeAudio(s.id) }
        }
    }

    fun duplicateSelected() {
        when (val s = _selection.value) {
            Selection.None -> Unit
            is Selection.OfClip -> edit { it.duplicateClip(s.id) }
            is Selection.OfOverlay -> {
                var copyId: String? = null
                edit { p -> p.duplicateOverlay(s.id)?.let { (next, copy) -> copyId = copy.id; next } }
                copyId?.let { _selection.value = Selection.OfOverlay(it) } ?: say("No free layer here")
            }
            is Selection.OfAudio -> {
                var ok = false
                edit { p -> p.duplicateAudio(s.id)?.also { ok = true } }
                if (!ok) say("No free audio lane here")
            }
        }
    }

    fun moveSelectedClip(delta: Int) {
        val id = (_selection.value as? Selection.OfClip)?.id ?: return
        edit { it.moveClip(id, delta) }
        _project.value?.let { p -> p.indexOfClip(id).takeIf { it >= 0 }?.let { seekTo(p.clipStartUs(it)) } }
    }

    fun trimClip(id: String, trimStartUs: Long? = null, trimEndUs: Long? = null) =
        edit("trim-$id") { it.trimClip(id, trimStartUs, trimEndUs) }

    /**
     * How far a clip's length may be nudged so that its end, which is a cut, lands on a beat.
     * [wantedUs] is the timeline length the finger is asking for. Returns the length to use.
     */
    private fun snapClipLength(project: Project, id: String, wantedUs: Long, toleranceUs: Long): Long {
        val beats = project.beatTimes()
        if (beats.isEmpty()) return wantedUs
        val index = project.indexOfClip(id)
        if (index < 0) return wantedUs
        val startUs = project.clipStartUs(index)
        return snapTo(startUs + wantedUs, beats, toleranceUs) - startUs
    }

    /**
     * Trims the head of a clip. The playhead is shifted by the same amount the clip shrank, which
     * keeps everything to the right of the handle still on screen while the handle follows the
     * finger. [base] is the clip as it was when the drag began. Returns true if the cut this
     * makes snapped onto a beat.
     */
    fun trimClipStart(base: Clip, sourceDeltaUs: Long, toleranceUs: Long = 0): Boolean {
        val project = _project.value ?: return false
        val before = project.clip(base.id)?.durationUs ?: return false
        val span = base.trimEndUs - base.trimStartUs
        val wantedUs = if (base.isImage) span - sourceDeltaUs else base.lengthOf(base.trimStartUs + sourceDeltaUs, base.trimEndUs)
        val lengthUs = snapClipLength(project, base.id, wantedUs, toleranceUs)
        val snapped = lengthUs != wantedUs
        val delta = when {
            !snapped -> sourceDeltaUs
            base.isImage -> span - lengthUs
            else -> base.trimStartForLength(lengthUs) - base.trimStartUs
        }
        edit("trim-${base.id}") {
            if (base.isImage) it.trimClip(base.id, trimEndUs = base.trimEndUs - delta)
            else it.trimClip(base.id, trimStartUs = base.trimStartUs + delta)
        }
        val now = _project.value ?: return false
        val clip = now.clip(base.id) ?: return false
        if (clip.durationUs != before) _playheadUs.value = (_playheadUs.value + (clip.durationUs - before)).coerceIn(0, now.durationUs)
        if (!clip.isImage) _trimPreview.value = TrimPreview(cuts.proxies.sourceOf(clip), clip.trimStartUs, atStart = true)
        return snapped
    }

    /** Trims the tail of a clip; see [trimClipStart]. */
    fun trimClipEnd(base: Clip, sourceDeltaUs: Long, toleranceUs: Long = 0): Boolean {
        val project = _project.value ?: return false
        val wantedUs = if (base.isImage) (base.trimEndUs - base.trimStartUs) + sourceDeltaUs else base.lengthOf(base.trimStartUs, base.trimEndUs + sourceDeltaUs)
        val lengthUs = snapClipLength(project, base.id, wantedUs, toleranceUs)
        val snapped = lengthUs != wantedUs
        val end = when {
            !snapped -> base.trimEndUs + sourceDeltaUs
            base.isImage -> base.trimStartUs + lengthUs
            else -> base.trimEndForLength(lengthUs)
        }
        edit("trim-${base.id}") { it.trimClip(base.id, trimEndUs = end) }
        val clip = _project.value?.clip(base.id) ?: return false
        if (!clip.isImage) {
            // The last frame that will be shown, not the first one that won't.
            _trimPreview.value = TrimPreview(cuts.proxies.sourceOf(clip), max(clip.trimStartUs, clip.trimEndUs - 34_000), atStart = false)
        }
        return snapped
    }

    /** The finger has let go of a trim handle. */
    fun endTrim() {
        _trimPreview.value = null
        seekTo(_playheadUs.value)
    }

    // -----------------------------------------------------------------------------------------
    // Order, freeze frames and the cover

    fun openReorder() {
        val project = _project.value ?: return
        if (project.clips.size < 2) {
            say("Add another clip to change the order")
            return
        }
        engine.pause()
        _panel.value = Panel.REORDER
    }

    /** Applies a new clip order as one step, and keeps the playhead on the clip that was moved. */
    fun reorderClips(ids: List<String>, movedId: String) {
        edit { it.reorderClips(ids) }
        _project.value?.let { p -> p.indexOfClip(movedId).takeIf { it >= 0 }?.let { seekTo(p.clipStartUs(it)) } }
    }

    /** Holds the frame under the playhead on screen for a couple of seconds. */
    fun freezeFrame() {
        val project = _project.value ?: return
        val t = _playheadUs.value
        val hit = project.clipAt(t) ?: return
        if (hit.clip.isImage) {
            say("A photo is already a still. Drag its end to hold it longer.")
            return
        }
        engine.pause()
        viewModelScope.launch {
            _busy.value = true
            val still = withContext(Dispatchers.IO) {
                // From the original, not the lighter preview copy: this picture goes in the export.
                val frame = cuts.thumbnails.exactFrame(hit.clip.uri, hit.sourceUs(t), maxSide = 3840) ?: return@withContext null
                val file = File(cuts.store.mediaDir(project.id), "freeze_${System.currentTimeMillis()}.jpg")
                val saved = runCatching { file.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 95, it) } }.getOrDefault(false)
                // The still stands where the clip stood at that instant, whatever its keyframes do next.
                val posed = hit.clip.withoutKeys(hit.sourceUs(t))
                if (saved) posed.frozenStill(Uri.fromFile(file).toString(), frame.width, frame.height) else null
            }
            _busy.value = false
            if (still == null) {
                say("Couldn't grab that frame")
                return@launch
            }
            var index = -1
            edit { p -> p.insertFreeze(t, still)?.also { index = it.second }?.first }
            val now = _project.value ?: return@launch
            if (index >= 0) {
                _selection.value = Selection.OfClip(still.id)
                seekTo(now.clipStartUs(index))
                say("Frame held for ${formatTime(still.durationUs)} · drag its end to change that")
            }
        }
    }

    /**
     * Plays the selected clip backwards. The first time, that means writing a backwards copy of
     * its footage, which takes a while; a clip that is already reversed just goes back to its
     * original.
     */
    fun reverseSelected() {
        val project = _project.value ?: return
        val clip = (_selection.value as? Selection.OfClip)?.let { project.clip(it.id) } ?: return
        if (clip.isImage || _reversing.value != null) return
        engine.pause()

        clip.unreversed()?.let { original ->
            viewModelScope.launch {
                if (cuts.importer.isReadable(original.uri)) {
                    edit { it.updateClip(clip.id) { original } }
                    say("Playing forwards again")
                } else {
                    say("The original clip is gone, so this one stays reversed")
                }
            }
            return
        }

        reverseJob = viewModelScope.launch {
            _reversing.value = 0f
            // The preview's decoders are handed back first: this needs one, and phones have few.
            rebuildJob?.cancel()
            engine.release()
            val out = File(cuts.store.mediaDir(project.id), "reversed_${System.currentTimeMillis()}.mp4")
            try {
                val result = cuts.reverser.reverse(clip.uri, clip.trimStartUs, clip.trimEndUs, out) { _reversing.value = it }
                edit { it.updateClip(clip.id) { now -> now.reversedInto(Uri.fromFile(result.file).toString(), result.durationUs, result.hasAudio) } }
                if (clip.hasAudio && !result.hasAudio) say("Reversed, without its sound")
            } catch (e: ReverseException) {
                say(e.message ?: "Couldn't reverse that clip")
            } finally {
                _reversing.value = null
                // Whether it worked, failed or was cancelled, the preview has to come back,
                // unless the editor itself has been closed in the meantime.
                if (viewModelScope.isActive) _project.value?.let { startPreview(it) }
            }
        }
    }

    fun cancelReverse() {
        reverseJob?.cancel()
    }

    /** Makes the frame under the playhead the cover; a second tap on the same frame undoes it. */
    fun toggleCover() {
        val project = _project.value ?: return
        if (project.clips.isEmpty()) return
        val t = _playheadUs.value
        val current = project.coverUs
        if (current != null && kotlin.math.abs(current - t) < 50_000) {
            edit { it.copy(coverUs = null) }
            say("Cover is the first frame again")
        } else {
            edit { it.copy(coverUs = t) }
            say("This frame is the cover")
        }
    }

    /** Saves the cover as a picture, taken from the finished video so it shows the finished look. */
    fun saveCoverImage() {
        val done = _exportUi.value as? ExportUi.Done ?: return
        if (_savingCover.value) return
        val (part, timeUs) = CoverSaver.locate(done.coverUs, done.parts)
        val file = done.files.getOrNull(part) ?: done.files.firstOrNull() ?: return
        viewModelScope.launch {
            _savingCover.value = true
            val name = file.displayName.substringBeforeLast('.') + "_cover.jpg"
            val saved = CoverSaver.save(getApplication(), file.uri, timeUs, name)
            _savingCover.value = false
            say(if (saved != null) "Cover saved to Pictures/Cuts" else "Couldn't save the cover")
        }
    }

    fun setGuide(guide: Guide) = cuts.settings.setGuide(if (guide == Guide.NONE) "" else guide.name)

    fun setSpeed(speed: Float) {
        val id = (_selection.value as? Selection.OfClip)?.id ?: return
        edit("speed-$id") { it.setClipSpeed(id, speed) }
    }

    /** Lays a ready-made speed curve over the selected clip and plays it from its start. */
    fun setSpeedShape(shape: SpeedShape) {
        val id = (_selection.value as? Selection.OfClip)?.id ?: return
        edit { it.setSpeedShape(id, shape) }
        val now = _project.value ?: return
        val index = now.indexOfClip(id)
        if (index >= 0) seekTo(now.clipStartUs(index))
    }

    fun setSpeedPoint(index: Int, speed: Float) {
        val id = (_selection.value as? Selection.OfClip)?.id ?: return
        edit("speed-point-$id-$index") { it.setSpeedPoint(id, index, speed) }
    }

    fun clearSpeedCurve() {
        val id = (_selection.value as? Selection.OfClip)?.id ?: return
        edit { it.clearSpeedCurve(id) }
    }

    fun setFilter(filter: Filter) = updateSelectedClip { it.copy(filter = filter, filterStrength = 1f) }

    fun setFilterStrength(value: Float) = updateSelectedClip("filter-strength") { it.copy(filterStrength = value) }

    fun setAdjust(key: String, block: (Adjust) -> Adjust) = updateSelectedClip("adjust-$key") { it.copy(adjust = block(it.adjust)) }

    /** Copies the selected clip's filter and adjustments to every clip. */
    fun applyLookToAll() {
        val source = selectedClip ?: return
        edit { p ->
            p.copy(clips = p.clips.map { it.copy(filter = source.filter, filterStrength = source.filterStrength, adjust = source.adjust) })
        }
        say("Look applied to all clips")
    }

    fun setTransform(key: String, block: (Transform) -> Transform) =
        updateSelectedClip("transform-$key") { it.copy(transform = block(it.transform)) }

    // -----------------------------------------------------------------------------------------
    // Keyframes

    /**
     * The time keyframes are set at for the selected clip, at the playhead. Null when the
     * playhead is somewhere else and the clip has keyframes: there is then no one moment a
     * change could belong to.
     */
    private fun clipKeyTime(project: Project, id: String): Long? {
        val index = project.indexOfClip(id)
        if (index < 0) return null
        val clip = project.clips[index]
        val local = _playheadUs.value - project.clipStartUs(index)
        if (clip.keys.isNotEmpty() && local !in 0..clip.durationUs) return null
        return clip.keyTimeAt(local.coerceIn(0, clip.durationUs))
    }

    private fun layerKeyTime(overlay: Overlay): Long? {
        val local = _playheadUs.value - overlay.startUs
        if (overlay.keys.isNotEmpty() && local !in 0..overlay.durationUs) return null
        return local.coerceIn(0, overlay.durationUs)
    }

    /** Changes where the selected clip or layer is, at the playhead: on a keyframe if it has any. */
    fun pose(key: String, block: (Pose) -> Pose) {
        when (val s = _selection.value) {
            is Selection.OfClip -> {
                val at = _project.value?.let { clipKeyTime(it, s.id) }
                if (at == null) say("Move the playhead onto the clip to change it there") else edit("pose-$key-${s.id}") { p -> p.updateClip(s.id) { it.withPose(at, block(it.poseAt(at))) } }
            }
            is Selection.OfOverlay -> {
                val at = _project.value?.overlay(s.id)?.let { layerKeyTime(it) }
                if (at == null) say("Move the playhead onto the layer to change it there") else edit("pose-$key-${s.id}") { p -> p.updateOverlay(s.id) { it.withPose(at, block(it.poseAt(at))) } }
            }
            else -> Unit
        }
    }

    /** Adds a keyframe at the playhead, or removes the one that is there. */
    fun toggleKeyframe() {
        when (val s = _selection.value) {
            is Selection.OfClip -> {
                val at = _project.value?.let { clipKeyTime(it, s.id) } ?: return say("Move the playhead onto the clip first")
                edit { p -> p.updateClip(s.id) { if (it.keys.keyNear(at) != null) it.withoutKeyAt(at) else it.withKeyAt(at) } }
            }
            is Selection.OfOverlay -> {
                val at = _project.value?.overlay(s.id)?.let { layerKeyTime(it) } ?: return say("Move the playhead onto the layer first")
                edit { p -> p.updateOverlay(s.id) { if (it.keys.keyNear(at) != null) it.withoutKeyAt(at) else it.withKeyAt(at) } }
            }
            else -> Unit
        }
    }

    /** Where the selection's keyframes fall on the timeline, in order. */
    fun keyMoments(project: Project, selection: Selection): List<Long> = when (selection) {
        is Selection.OfClip -> {
            val index = project.indexOfClip(selection.id)
            if (index < 0) emptyList()
            else {
                val start = project.clipStartUs(index)
                project.clips[index].let { clip -> clip.keys.mapNotNull { key -> clip.localOfKey(key.atUs)?.let { start + it } } }
            }
        }
        is Selection.OfOverlay -> project.overlay(selection.id)?.let { o -> o.keys.filter { it.atUs in 0..o.durationUs }.map { o.startUs + it.atUs } }.orEmpty()
        else -> emptyList()
    }

    fun jumpToKeyframe(forward: Boolean) {
        val project = _project.value ?: return
        val moments = keyMoments(project, _selection.value)
        val t = _playheadUs.value
        val target = if (forward) moments.firstOrNull { it > t + 20_000 } else moments.lastOrNull { it < t - 20_000 }
        target?.let(::seekTo)
    }

    fun setKeyEase(ease: Ease) {
        when (val s = _selection.value) {
            is Selection.OfClip -> {
                val at = _project.value?.let { clipKeyTime(it, s.id) } ?: return
                edit { p -> p.updateClip(s.id) { it.withKeyEase(at, ease) } }
            }
            is Selection.OfOverlay -> {
                val at = _project.value?.overlay(s.id)?.let { layerKeyTime(it) } ?: return
                edit { p -> p.updateOverlay(s.id) { it.withKeyEase(at, ease) } }
            }
            else -> Unit
        }
    }

    /** Takes every keyframe off the selection, leaving it as it looks right now. */
    fun clearKeyframes() {
        val t = _playheadUs.value
        when (val s = _selection.value) {
            is Selection.OfClip -> edit { p ->
                val index = p.indexOfClip(s.id)
                if (index < 0) null
                else p.updateClip(s.id) { it.withoutKeys(it.keyTimeAt((t - p.clipStartUs(index)).coerceIn(0, it.durationUs))) }
            }
            is Selection.OfOverlay -> edit { p -> p.updateOverlay(s.id) { it.withoutKeys((t - it.startUs).coerceIn(0, it.durationUs)) } }
            else -> Unit
        }
    }

    // -----------------------------------------------------------------------------------------
    // Volume points

    /** The moment of its own file the selected sound has reached at the playhead; null if the playhead is elsewhere. */
    private fun soundTime(project: Project): Long? = when (val s = _selection.value) {
        is Selection.OfClip -> {
            val index = project.indexOfClip(s.id)
            val clip = project.clips.getOrNull(index)
            val local = _playheadUs.value - project.clipStartUs(index)
            if (clip == null || clip.isImage || local !in 0..clip.durationUs) null else clip.timing.sourceAt(local)
        }
        is Selection.OfAudio -> project.audioClip(s.id)?.let { a ->
            val local = _playheadUs.value - a.startUs
            if (local !in 0..a.durationUs) null else a.trimStartUs + local
        }
        else -> null
    }

    /** Sets the volume: for the whole sound, or at the playhead once the sound has volume points. */
    fun setVolume(volume: Float) {
        val project = _project.value ?: return
        when (val s = _selection.value) {
            is Selection.OfClip -> {
                val clip = project.clip(s.id) ?: return
                if (clip.volumeKeys.isEmpty()) return edit("volume") { p -> p.updateClip(s.id) { it.copy(volume = volume, muted = false) } }
                val at = soundTime(project) ?: return say("Move the playhead onto the clip to set its volume there")
                edit("volume-point") { p -> p.updateClip(s.id) { it.copy(volumeKeys = it.volumeKeys.withVolume(at, volume), muted = false) } }
            }
            is Selection.OfAudio -> {
                val sound = project.audioClip(s.id) ?: return
                if (sound.volumeKeys.isEmpty()) return edit("volume") { p -> p.updateAudio(s.id) { it.copy(volume = volume) } }
                val at = soundTime(project) ?: return say("Move the playhead onto the sound to set its volume there")
                edit("volume-point") { p -> p.updateAudio(s.id) { it.copy(volumeKeys = it.volumeKeys.withVolume(at, volume)) } }
            }
            else -> Unit
        }
    }

    /** Adds a volume point at the playhead, or removes the one that is there. */
    fun toggleVolumePoint() {
        val project = _project.value ?: return
        val at = soundTime(project) ?: return say("Move the playhead onto the sound first")
        when (val s = _selection.value) {
            is Selection.OfClip -> edit { p ->
                p.updateClip(s.id) { c ->
                    if (c.volumeKeys.pointNear(at) != null) c.copy(volumeKeys = c.volumeKeys.withoutPoint(at))
                    else c.copy(volumeKeys = c.volumeKeys.withVolume(at, c.volumeAt(at)))
                }
            }
            is Selection.OfAudio -> edit { p ->
                p.updateAudio(s.id) { a ->
                    if (a.volumeKeys.pointNear(at) != null) a.copy(volumeKeys = a.volumeKeys.withoutPoint(at))
                    else a.copy(volumeKeys = a.volumeKeys.withVolume(at, a.volumeAt(at)))
                }
            }
            else -> Unit
        }
    }

    fun clearVolumePoints() {
        when (val s = _selection.value) {
            is Selection.OfClip -> edit { p -> p.updateClip(s.id) { it.copy(volumeKeys = emptyList()) } }
            is Selection.OfAudio -> edit { p -> p.updateAudio(s.id) { it.copy(volumeKeys = emptyList()) } }
            else -> Unit
        }
    }

    /** Volume of the selected sound at the playhead, and whether a point sits exactly there. */
    fun volumeNow(project: Project, selection: Selection, playheadUs: Long): Pair<Float, Boolean>? = when (selection) {
        is Selection.OfClip -> project.clip(selection.id)?.let { clip ->
            val index = project.indexOfClip(selection.id)
            val at = clip.timing.sourceAt((playheadUs - project.clipStartUs(index)).coerceIn(0, clip.durationUs))
            clip.volumeAt(at) to (clip.volumeKeys.pointNear(at) != null)
        }
        is Selection.OfAudio -> project.audioClip(selection.id)?.let { a ->
            val at = a.trimStartUs + (playheadUs - a.startUs).coerceIn(0, a.durationUs)
            a.volumeAt(at) to (a.volumeKeys.pointNear(at) != null)
        }
        else -> null
    }

    // -----------------------------------------------------------------------------------------
    // Punch-ins

    /** How many sentences were heard in the selected clip; 0 if it hasn't been listened to. */
    fun sentencesIn(project: Project, clip: Clip): Int = project.sentenceStarts(clip).size

    fun punchInOnSentences(amount: Float = DEFAULT_PUNCH) {
        val id = (_selection.value as? Selection.OfClip)?.id ?: return
        var done = false
        edit { p -> p.punchInOnSentences(id, amount)?.also { done = true } }
        if (done) {
            say("Punched in on every other sentence")
            _project.value?.let { p -> p.indexOfClip(id).takeIf { it >= 0 }?.let { seekTo(p.clipStartUs(it)) } }
        } else {
            say("Make captions for this clip first, so Cuts knows where its sentences are")
        }
    }

    fun punchInOnJumpCuts(amount: Float = DEFAULT_PUNCH) {
        var done = false
        edit { p -> p.punchInOnJumpCuts(amount)?.also { done = true } }
        say(if (done) "Every other jump cut is now a little closer" else "There are no jump cuts here: clips cut from one take, side by side")
    }

    // -----------------------------------------------------------------------------------------
    // Templates and project files

    /** Keeps this edit, without its footage, as a template. */
    fun saveAsTemplate(name: String) {
        val project = _project.value ?: return
        if (project.clips.isEmpty()) return
        viewModelScope.launch {
            val saved = runCatching { cuts.templates.save(project.toTemplate(name.ifBlank { project.name })) }
            say(if (saved.isSuccess) "Saved to your templates" else "Couldn't save the template")
        }
    }

    private val _bundling = MutableStateFlow<Float?>(null)

    /** How far saving the project file has got, 0 to 1; null when none is being saved. */
    val bundling: StateFlow<Float?> = _bundling

    private var bundleJob: Job? = null

    /** Writes the project and all its media into one file at [target]. */
    fun saveProjectFile(target: Uri) {
        val project = _project.value ?: return
        if (bundleJob?.isActive == true) return
        engine.pause()
        bundleJob = viewModelScope.launch {
            _bundling.value = 0f
            try {
                val total = cuts.bundles.sizeOf(project).coerceAtLeast(1)
                val saved = cuts.bundles.save(project, target) { done -> _bundling.value = (done.toFloat() / total).coerceIn(0f, 1f) }
                say(if (saved.missing == 0) "Project file saved" else "Saved, but ${saved.missing} of its files couldn't be read and were left out")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: TemplateProblem) {
                say(e.message ?: "Couldn't save the project file")
            } catch (e: Exception) {
                say("Couldn't save the project file. Is there enough free space?")
            } finally {
                _bundling.value = null
            }
        }
    }

    fun cancelProjectFile() {
        bundleJob?.cancel()
    }

    fun setMotion(motion: Motion) = updateSelectedClip { it.copy(motion = motion) }

    fun extractAudio() {
        val id = (_selection.value as? Selection.OfClip)?.id ?: return
        var ok = false
        edit { p -> p.extractAudio(id)?.also { ok = true } }
        say(if (ok) "Sound moved to its own lane" else "This clip has no sound to extract")
    }

    // -----------------------------------------------------------------------------------------
    // Transitions and canvas

    fun openTransition(clipId: String) {
        _transitionClip.value = clipId
        _selection.value = Selection.None
        _panel.value = Panel.TRANSITION
    }

    fun setTransition(transition: Transition) {
        val id = _transitionClip.value ?: return
        edit { it.updateClip(id) { c -> c.copy(transitionIn = transition) } }
        // Show the result straight away: replay from just before the cut.
        _project.value?.let { p ->
            val index = p.indexOfClip(id)
            if (index > 0 && transition != Transition.NONE) {
                seekTo(max(0, p.clipStartUs(index) - 700_000))
                engine.play()
            }
        }
    }

    fun setTransitionDuration(us: Long) {
        val id = _transitionClip.value ?: return
        edit("transition-length") { it.updateClip(id) { c -> c.copy(transitionUs = us) } }
    }

    fun applyTransitionToAll() {
        val source = _transitionClip.value?.let { _project.value?.clip(it) } ?: return
        edit { p ->
            p.copy(
                clips = p.clips.mapIndexed { i, c ->
                    if (i == 0) c else c.copy(transitionIn = source.transitionIn, transitionUs = source.transitionUs)
                },
            )
        }
        say("Transition applied to every cut")
    }

    fun setRatio(ratio: AspectRatio) = edit { it.copy(ratio = ratio) }

    fun setBackgroundColor(color: Int) = edit { it.copy(background = it.background.copy(color = color, blur = false)) }

    fun setBackgroundBlur(blur: Boolean) = edit { it.copy(background = it.background.copy(blur = blur)) }

    // -----------------------------------------------------------------------------------------
    // Overlays

    private fun addOverlay(content: OverlayContent, thenOpen: Panel): Boolean {
        var created: Overlay? = null
        edit { p -> p.addOverlay(content, _playheadUs.value)?.let { (next, overlay) -> created = overlay; next } }
        val overlay = created
        if (overlay == null) {
            say(if (_project.value?.clips.isNullOrEmpty()) "Add a clip first" else "Too many layers at this point")
            return false
        }
        _selection.value = Selection.OfOverlay(overlay.id)
        _panel.value = thenOpen
        return true
    }

    fun addText() = addOverlay(OverlayContent.Text(text = ""), Panel.TEXT)

    fun addEmoji(emoji: String) = addOverlay(OverlayContent.Emoji(emoji), Panel.NONE)

    fun addImageOverlay(uri: Uri) {
        viewModelScope.launch {
            cuts.probe.keepAccess(uri)
            val probed = cuts.probe.visual(uri)
            if (probed == null) say("Couldn't open that image")
            else addOverlay(OverlayContent.Image(cuts.importer.keep(uri, projectId), probed.width, probed.height), Panel.NONE)
        }
    }

    fun updateSelectedOverlay(key: String? = null, block: (Overlay) -> Overlay) {
        val id = (_selection.value as? Selection.OfOverlay)?.id ?: return
        edit(key) { it.updateOverlay(id, block) }
    }

    /** Text looks the person has kept, newest first. They belong to the app, not to one project. */
    val savedTextStyles: StateFlow<List<SavedTextStyle>> = cuts.settings.textStyles
        .map { json -> runCatching { styleJson.decodeFromString<List<SavedTextStyle>>(json) }.getOrDefault(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun saveTextStyle() {
        val style = (_selection.value as? Selection.OfOverlay)?.let { _project.value?.overlay(it.id) }?.textStyle() ?: return
        val kept = (listOf(style) + savedTextStyles.value.filterNot { it == style }).take(SavedTextStyle.MAX_SAVED)
        cuts.settings.setTextStyles(styleJson.encodeToString(kept))
        say("Style saved · hold it to remove")
    }

    fun applyTextStyle(style: SavedTextStyle) = updateSelectedOverlay { it.withTextStyle(style) }

    fun forgetTextStyle(style: SavedTextStyle) {
        cuts.settings.setTextStyles(styleJson.encodeToString(savedTextStyles.value.filterNot { it == style }))
    }

    fun updateSelectedText(key: String? = null, block: (OverlayContent.Text) -> OverlayContent.Text) =
        updateSelectedOverlay(key) { o ->
            val text = o.content as? OverlayContent.Text ?: return@updateSelectedOverlay o
            o.copy(content = block(text))
        }

    fun placeOverlay(id: String, startUs: Long, durationUs: Long) = edit("place-$id") { it.placeOverlay(id, startUs, durationUs) }

    /** Beats, cuts and the playhead: what a dragged bar's ends are drawn to. */
    private fun snapPoints(project: Project, exceptAudio: String? = null): List<Long> {
        val beats = project.audio.filter { it.id != exceptAudio }.flatMap { it.beatsOnTimeline() }
        return (beats + project.clipBoundaries().toList() + _playheadUs.value).distinct().sorted()
    }

    /** Slides a layer along its lane. Returns true if one of its ends snapped to something. */
    fun moveOverlay(base: Overlay, deltaUs: Long, toleranceUs: Long): Boolean {
        val project = _project.value ?: return false
        val wanted = (base.startUs + deltaUs).coerceIn(0, max(0, project.durationUs - base.durationUs))
        val start = snapSpan(wanted, base.durationUs, snapPoints(project), toleranceUs)
        placeOverlay(base.id, start, base.durationUs)
        return start != wanted
    }

    fun trimOverlayStart(base: Overlay, deltaUs: Long, toleranceUs: Long): Boolean {
        val project = _project.value ?: return false
        val wanted = base.startUs + deltaUs.coerceIn(-base.startUs, base.durationUs - Overlay.MIN_DURATION_US)
        val start = snapTo(wanted, snapPoints(project), toleranceUs).coerceIn(0, base.endUs - Overlay.MIN_DURATION_US)
        placeOverlay(base.id, start, base.endUs - start)
        return start != wanted
    }

    fun trimOverlayEnd(base: Overlay, deltaUs: Long, toleranceUs: Long): Boolean {
        val project = _project.value ?: return false
        val wanted = base.endUs + deltaUs
        val end = snapTo(wanted, snapPoints(project), toleranceUs)
        placeOverlay(base.id, base.startUs, end - base.startUs)
        return end != wanted
    }

    /** Removes a text layer the user opened and closed without typing anything. */
    fun discardEmptyText() {
        val overlay = selectedOverlay ?: return
        val text = overlay.content as? OverlayContent.Text ?: return
        if (text.text.isNotBlank()) return
        edit { it.removeOverlay(overlay.id) }
        // An abandoned caption shouldn't leave steps behind in the history.
        while (undoStack.lastOrNull()?.overlay(overlay.id) != null) undoStack.removeLast()
        val now = _project.value
        if (now != null && undoStack.lastOrNull()?.copy(updatedAt = now.updatedAt) == now) undoStack.removeLast()
        _canUndo.value = undoStack.isNotEmpty()
    }

    /** Applies a drag / pinch / twist made directly on the preview to whatever is selected. */
    fun transformOnCanvas(panX: Float, panY: Float, zoom: Float, rotation: Float) {
        when (_selection.value) {
            // A clip or layer with keyframes takes the change on the keyframe at the playhead,
            // or on a new one there. Without keyframes it simply moves.
            is Selection.OfOverlay, is Selection.OfClip -> pose("canvas") {
                it.copy(x = it.x + panX, y = it.y + panY, scale = it.scale * zoom, rotation = it.rotation + rotation)
            }
            else -> Unit
        }
    }

    // -----------------------------------------------------------------------------------------
    // Audio lanes

    fun updateSelectedAudio(key: String? = null, block: (AudioClip) -> AudioClip) {
        val id = (_selection.value as? Selection.OfAudio)?.id ?: return
        edit(key) { it.updateAudio(id, block) }
    }

    fun placeAudio(id: String, startUs: Long? = null, trimStartUs: Long? = null, trimEndUs: Long? = null) =
        edit("place-$id") { it.placeAudio(id, startUs, trimStartUs, trimEndUs) }

    /** Slides a sound along its lane. Its own beats move with it, so they are not snap targets. */
    fun moveAudio(base: AudioClip, deltaUs: Long, toleranceUs: Long): Boolean {
        val project = _project.value ?: return false
        val wanted = (base.startUs + deltaUs).coerceAtLeast(0)
        val start = snapSpan(wanted, base.durationUs, snapPoints(project, exceptAudio = base.id), toleranceUs).coerceAtLeast(0)
        placeAudio(base.id, startUs = start)
        return start != wanted
    }

    fun trimAudioStart(base: AudioClip, deltaUs: Long, toleranceUs: Long): Boolean {
        val project = _project.value ?: return false
        val lowest = -min(base.trimStartUs, base.startUs)
        val highest = base.durationUs - AudioClip.MIN_DURATION_US
        val wanted = deltaUs.coerceIn(lowest, highest)
        val delta = (snapTo(base.startUs + wanted, snapPoints(project, exceptAudio = base.id), toleranceUs) - base.startUs).coerceIn(lowest, highest)
        // Trimming the head moves the start with it, so the rest of the clip stays in sync.
        placeAudio(base.id, startUs = base.startUs + delta, trimStartUs = base.trimStartUs + delta)
        return delta != wanted
    }

    fun trimAudioEnd(base: AudioClip, deltaUs: Long, toleranceUs: Long): Boolean {
        val project = _project.value ?: return false
        val wanted = base.endUs + deltaUs
        val end = snapTo(wanted, snapPoints(project, exceptAudio = base.id), toleranceUs)
        placeAudio(base.id, trimEndUs = base.trimEndUs + (end - base.endUs))
        return end != wanted
    }

    // -----------------------------------------------------------------------------------------
    // Beats

    private val selectedAudioClip: AudioClip?
        get() = (_selection.value as? Selection.OfAudio)?.let { _project.value?.audioClip(it.id) }

    /** Listens to the selected sound and marks its beats. */
    fun findBeats() {
        val audio = selectedAudioClip ?: return
        if (_findingBeats.value) return
        viewModelScope.launch {
            _findingBeats.value = true
            val wave = cuts.waveforms.of(audio.uri, audio.sourceDurationUs)
            val beats = wave?.let {
                // The meter reports every rise a touch late; take that off so beats sit on the hits.
                withContext(Dispatchers.Default) { BeatFinder.find(it.bands).map { beat -> max(0L, beat - LoudnessMeter.DELAY_US) } }
            }.orEmpty()
            _findingBeats.value = false
            when {
                wave == null -> say("Couldn't read this sound")
                beats.isEmpty() -> say("No steady beat found. Play it and tap Mark on each beat.")
                else -> {
                    edit { it.updateAudio(audio.id) { a -> a.copy(beats = beats) } }
                    say("${beats.size} beats · ${BeatFinder.tempo(beats)} a minute")
                }
            }
        }
    }

    fun fewerBeats() = updateSelectedAudio { it.copy(beats = BeatFinder.halve(it.beats)) }

    fun moreBeats() = updateSelectedAudio { it.copy(beats = BeatFinder.double(it.beats)) }

    fun clearBeats() = updateSelectedAudio { it.copy(beats = emptyList()) }

    /** Adds a beat at the playhead. Works while playing, so beats can be tapped in by ear. */
    fun markBeat() {
        val audio = selectedAudioClip ?: return
        val t = if (engine.isPlaying.value) engine.positionUs else _playheadUs.value
        if (t !in audio.startUs..audio.endUs) {
            say("Move the playhead onto this sound first")
            return
        }
        edit { it.markBeat(audio.id, t) }
    }

    /** Moves the playhead to the beat before or after it. */
    fun jumpToBeat(forward: Boolean) {
        val beats = _project.value?.beatTimes().orEmpty()
        val t = _playheadUs.value
        // A little slack, or "next" from a beat would find the same beat again.
        val target = if (forward) beats.firstOrNull { it > t + 20_000 } else beats.lastOrNull { it < t - 20_000 }
        if (target == null) say(if (beats.isEmpty()) "No beats marked yet" else if (forward) "That was the last beat" else "That was the first beat")
        else {
            engine.pause()
            seekTo(target)
        }
    }

    fun startRecording(): Boolean {
        val project = _project.value ?: return false
        if (project.clips.isEmpty() || _recording.value) return false
        val file = File(cuts.store.mediaDir(project.id), "voice_${System.currentTimeMillis()}.m4a")
        if (!recorder.start(file)) {
            say("Couldn't start the microphone")
            return false
        }
        if (_playheadUs.value >= project.durationUs - 200_000) seekTo(0)
        recordingStartUs = _playheadUs.value
        _recording.value = true
        engine.play()
        return true
    }

    fun stopRecording() {
        if (!_recording.value) return
        _recording.value = false
        engine.pause()
        val file = recorder.stop() ?: return
        viewModelScope.launch {
            val clip = cuts.probe.audio(Uri.fromFile(file), AudioKind.VOICE, recordingStartUs, "Voice-over")
            if (clip == null) {
                file.delete()
                say("Nothing was recorded")
            } else {
                placeNewAudio(clip.copy(name = "Voice-over"))
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Export

    private val sourceFrameRate: Int
        get() = _project.value?.clips?.filterNot { it.isImage }?.maxOfOrNull { it.frameRate } ?: 30

    fun planFor(destination: Destination, custom: CustomSettings): ExportPlan? =
        _project.value?.takeIf { it.clips.isNotEmpty() }?.let { ExportPlanner.plan(it, destination, sourceFrameRate, custom) }

    fun openExport() {
        if (_project.value?.clips.isNullOrEmpty()) {
            say("Add a clip first")
            return
        }
        engine.pause()
        _panel.value = Panel.NONE
        _exportUi.value = ExportUi.Choosing
    }

    fun startExport(destination: Destination, custom: CustomSettings) {
        val project = _project.value ?: return
        val plan = planFor(destination, custom) ?: return
        if (cuts.exports.isRunning) {
            say("Another export is still running")
            return
        }
        rebuildJob?.cancel()
        // Phones have a small, fixed number of hardware codecs. Hand the preview's back before
        // asking for an encoder, or the export can fail on mid-range chipsets.
        engine.release()
        _exportUi.value = ExportUi.Running(0, plan.parts.size, 0f)
        // From here the render belongs to the app: it carries on if this screen goes away.
        cuts.exports.start(project, plan)
    }

    fun cancelExport() = cuts.exports.cancel()

    fun backToExportChoices() {
        cuts.exports.acknowledge()
        _exportUi.value = ExportUi.Choosing
    }

    fun closeExport() {
        if (_exportUi.value is ExportUi.Running) return
        cuts.exports.acknowledge()
        ExportService.clearResult(getApplication())
        _exportUi.value = ExportUi.Hidden
        _project.value?.let { startPreview(it) }
    }

    // -----------------------------------------------------------------------------------------
    // Captions

    val lastSpeechPack: String get() = cuts.settings.speechPack
    val lastSpeechLanguage: String? get() = cuts.settings.speechLanguage

    fun onMeteredConnection(): Boolean = cuts.downloads.onMeteredConnection()

    fun downloadPack(pack: SpeechPack) {
        if (cuts.downloads.isRunning) say("One download at a time") else cuts.downloads.start(pack)
    }

    fun cancelDownload() = cuts.downloads.cancel()

    fun deletePack(pack: SpeechPack) {
        if (cuts.captioner.isRunning) say("That pack is in use") else cuts.packs.delete(pack)
    }

    /** True while captions are being made for this project (not for another one). */
    val captioningThis: Boolean get() = cuts.captioner.projectId == projectId

    /**
     * Starts writing down everything said in the project, with [pack]. [language] is a code, or
     * empty to let the pack work it out. Editing can carry on meanwhile: what comes back belongs
     * to the footage, not to where it sits on the timeline.
     */
    fun makeCaptions(pack: SpeechPack, language: String) {
        val project = _project.value ?: return
        when {
            cuts.captioner.isRunning -> say("Captions are already being made")
            pack.id !in cuts.packs.installed.value -> say("Download that pack first")
            else -> {
                val sources = project.spokenSources()
                if (sources.isEmpty()) {
                    say("Nothing here has sound to caption")
                    return
                }
                cuts.settings.speechPack = pack.id
                cuts.settings.speechLanguage = language
                cuts.captioner.start(projectId, pack, language, sources)
                _panel.value = Panel.CAPTIONS
            }
        }
    }

    fun cancelCaptions() = cuts.captioner.cancel()

    private fun takeCaptions(outcome: CaptionOutcome) {
        cuts.captioner.take(outcome)
        when (val result = outcome.result) {
            is CaptionResult.Done -> {
                val current = _project.value ?: return
                // Footage removed while its captions were being made has nothing to hang them on.
                val inUse = current.mediaRefs().mapTo(HashSet()) { it.uri }
                val fresh = result.transcripts.filterKeys { it in inUse }
                if (fresh.isEmpty()) {
                    say("No speech was found")
                    return
                }
                val before = current.cues().size
                edit { p ->
                    // Listening again replaces the words. Second lines are timed against the
                    // file, not the words, so the ones already there still fit and are kept.
                    fresh.entries.fold(p) { acc, (uri, transcript) ->
                        acc.withTranscript(uri, transcript.copy(second = acc.transcripts[uri]?.second.orEmpty()))
                    }
                        .let { it.copy(captionStyle = it.captionStyle.copy(visible = true)) }
                }
                val made = (_project.value?.cues()?.size ?: 0) - before
                val quiet = result.silent.size
                say(
                    when {
                        made <= 0 -> "Captions updated"
                        quiet > 0 -> "$made captions added · nothing was said in $quiet of the sounds"
                        else -> "$made captions added"
                    },
                )
            }
            is CaptionResult.Failed -> say(result.message)
            CaptionResult.Cancelled -> say("Captions cancelled")
        }
    }

    fun setCaptionStyle(key: String? = null, block: (CaptionStyle) -> CaptionStyle) =
        edit(key?.let { "caption-$it" }) { it.copy(captionStyle = block(it.captionStyle)) }

    /** Jumps to a caption, landing just inside it so it shows. */
    fun seekToCue(cue: Cue) {
        engine.pause()
        seekTo(cue.startUs + min(20_000L, (cue.endUs - cue.startUs) / 2))
    }

    fun editCue(cue: Cue) {
        seekToCue(cue)
        _editingCue.value = cue.source
        _panel.value = Panel.CAPTION_EDIT
    }

    /** Opens the caption editor on a new caption that will start at the playhead. */
    fun typeCaption() {
        engine.pause()
        _editingCue.value = null
        _panel.value = Panel.CAPTION_EDIT
    }

    /**
     * Saves what the caption editor holds: a correction, a new caption, or (if empty) a removal.
     * [second] is the line under it; null leaves that as it was.
     */
    fun commitCaption(text: String, second: String? = null) {
        val source = _editingCue.value
        val project = _project.value
        if (source != null && project != null) {
            val was = project.cues().firstOrNull { it.source == source }
            edit { p ->
                // The second line goes in first: changing the words renumbers them.
                val lined = if (second != null && text.isNotBlank() && second.trim() != was?.second.orEmpty()) p.setCueSecond(source, second) else p
                if (was == null || text.trim() != was.text) lined.setCueText(source, text) else lined
            }
        } else if (text.isNotBlank()) {
            val id = newId()
            edit { p -> p.addFreeCaption(_playheadUs.value, text.trim(), id).let { if (second.isNullOrBlank()) it else it.setCueSecond(CueSource.Free(id), second) } }
        }
        _editingCue.value = null
        _panel.value = Panel.CAPTIONS
    }

    /** Uses a subtitle file as the second line of the captions already there, matching by time. */
    fun importSecondLines(uri: Uri) {
        viewModelScope.launch {
            val captions = readSubtitles(uri)
            val project = _project.value ?: return@launch
            when {
                captions == null -> say("Couldn't read that file")
                captions.isEmpty() -> say("No captions were found in that file")
                else -> {
                    val (lined, filled) = project.withSecondLinesFrom(captions)
                    if (filled == 0) say("Nothing in that file lines up with these captions")
                    else {
                        edit { lined.copy(captionStyle = lined.captionStyle.copy(secondLine = true)) }
                        say("$filled captions got a second line")
                    }
                }
            }
        }
    }

    /** Reads a .srt or .vtt file. Null if it couldn't be read at all. */
    private suspend fun readSubtitles(uri: Uri): List<FreeCaption>? = withContext(Dispatchers.IO) {
        runCatching {
            getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                // Subtitle files are small. Anything huge is not one.
                val held = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (held.size() <= MAX_SUBTITLE_BYTES) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    held.write(buffer, 0, n)
                }
                if (held.size() > MAX_SUBTITLE_BYTES) null else parseSubtitles(held.toByteArray().toString(Charsets.UTF_8).removePrefix("\uFEFF"))
            }
        }.getOrNull()
    }

    fun deleteEditedCaption() {
        _editingCue.value?.let { source -> edit { it.deleteCue(source) } }
        _editingCue.value = null
        _panel.value = Panel.CAPTIONS
    }

    fun placeFreeCaption(id: String, startUs: Long, endUs: Long) = edit("caption-place-$id") { it.placeFreeCaption(id, startUs, endUs) }

    fun removeAllCaptions() {
        edit { it.withoutCaptions() }
        say("Captions removed · Undo brings them back")
    }

    /** Reads a subtitle file (.srt or .vtt) in as captions of their own. */
    fun importSubtitles(uri: Uri) {
        viewModelScope.launch {
            val captions = readSubtitles(uri)
            val total = _project.value?.durationUs ?: 0
            val fitting = captions.orEmpty().filter { it.startUs < total }
            when {
                captions == null -> say("Couldn't read that file")
                captions.isEmpty() -> say("No captions were found in that file")
                fitting.isEmpty() -> say("Those captions all start after the video ends")
                else -> {
                    edit { p -> p.copy(freeCaptions = (p.freeCaptions + fitting).sortedBy { it.startUs }, captionStyle = p.captionStyle.copy(visible = true)) }
                    say(if (fitting.size < captions.size) "${fitting.size} captions added · ${captions.size - fitting.size} were past the end" else "${fitting.size} captions added")
                    _panel.value = Panel.CAPTIONS
                }
            }
        }
    }

    /** Writes the captions out as a .srt file wherever the person chose. */
    fun exportSubtitles(uri: Uri) {
        val cues = _project.value?.cues().orEmpty()
        if (cues.isEmpty()) return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(formatSrt(cues).toByteArray(Charsets.UTF_8)) } != null
                }.getOrDefault(false)
            }
            say(if (ok) "Subtitle file saved · ${cues.size} captions" else "Couldn't write that file")
        }
    }

    // -----------------------------------------------------------------------------------------
    // Pauses

    /** Opens the pauses panel on the selected clip and starts listening for where the talk is. */
    fun openPauses() {
        val project = _project.value ?: return
        val clip = (_selection.value as? Selection.OfClip)?.let { project.clip(it.id) } ?: return
        if (clip.isImage || !clip.hasAudio) {
            say("This clip has no sound to listen to")
            return
        }
        if (clip.reversedFrom != null) {
            say("Pauses can't be found in a reversed clip")
            return
        }
        engine.pause()
        _panel.value = Panel.PAUSES
        val known = _speechMap.value
        if (known != null && known.clipId == clip.id && known.uri == clip.uri && known.fromUs <= clip.trimStartUs && known.toUs >= clip.trimEndUs) return
        _speechMap.value = null
        listenJob?.cancel()
        listenJob = viewModelScope.launch {
            _listening.value = true
            try {
                val spans = runCatching { cuts.recognizer.findSpeech(clip.uri, clip.trimStartUs, clip.trimEndUs, minSilenceSeconds = 0.2f) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                    .getOrNull()
                if (spans == null) {
                    say("Couldn't listen to this clip")
                    if (_panel.value == Panel.PAUSES) _panel.value = Panel.NONE
                } else {
                    val speech = spans.map { Stretch(clip.trimStartUs + it.startUs, clip.trimStartUs + it.endUs) }
                    _speechMap.value = SpeechMap(clip.id, clip.uri, clip.trimStartUs, clip.trimEndUs, speech)
                    // Bring the first pause under the playhead, so what will go can be seen.
                    val index = _project.value?.indexOfClip(clip.id) ?: -1
                    val firstEnd = speech.firstOrNull()?.endUs
                    if (index >= 0 && firstEnd != null && speech.size > 1 && _panel.value == Panel.PAUSES) {
                        seekTo(_project.value!!.clipStartUs(index) + clip.timing.localAt(firstEnd))
                    }
                }
            } finally {
                _listening.value = false
            }
        }
    }

    /** What cutting the pauses would do to the clip the panel is open on, for the given settings. */
    fun pausePlan(map: SpeechMap, minPauseUs: Long, padUs: Long): SilencePlan? {
        val clip = _project.value?.clip(map.clipId) ?: return null
        if (clip.uri != map.uri) return null
        return planSilenceCut(map.speech, max(clip.trimStartUs, map.fromUs), min(clip.trimEndUs, map.toUs), minPauseUs, padUs)
    }

    fun showPauses(clipId: String?, plan: SilencePlan?) {
        val clip = _project.value?.clip(clipId)
        _pauseMarks.value = if (clip == null || plan == null || plan.pauses == 0) null else {
            val going = ArrayList<Stretch>()
            var at = clip.trimStartUs
            for (kept in plan.keep) {
                if (kept.startUs > at) going += Stretch(at, kept.startUs)
                at = kept.endUs
            }
            if (clip.trimEndUs > at) going += Stretch(at, clip.trimEndUs)
            PauseMarks(clip.id, going)
        }
    }

    fun cutPauses(map: SpeechMap, minPauseUs: Long, padUs: Long) {
        val plan = pausePlan(map, minPauseUs, padUs) ?: return
        if (plan.pauses == 0) {
            say(if (map.speech.isEmpty()) "No speech was found in this clip" else "No pauses that long")
            return
        }
        edit { it.keepStretches(map.clipId, plan.keep) }
        _speechMap.value = null
        _panel.value = Panel.NONE
        say("${plan.pauses} ${if (plan.pauses == 1) "pause" else "pauses"} cut · ${formatTime(plan.removedUs)} shorter")
    }

    // -----------------------------------------------------------------------------------------
    // Preview sources

    /** Brings the preview up, unless something that must finish first is in the way. */
    private fun startPreview(project: Project) {
        if (_missing.value.isNotEmpty()) return
        val exportingThis = (cuts.exports.state.value as? ExportState.Running)?.projectId == projectId
        if (exportingThis) return
        cuts.proxies.request(project.clips)
        engine.setProject(project, _playheadUs.value)
    }

    /**
     * Switches the preview to stand-in copies that have just become ready. That means rebuilding
     * the player, so it waits for a pause instead of interrupting playback.
     */
    private fun applyProxies() {
        if (!proxiesChanged || engine.isPlaying.value) return
        proxiesChanged = false
        _project.value?.let { syncEngine(it) }
    }

    // -----------------------------------------------------------------------------------------
    // Missing media

    private suspend fun findMissing(project: Project): List<MediaRef> =
        project.mediaRefs().filterNot { cuts.importer.isReadable(it.uri) }

    /** Replaces a file that has gone missing with one the person picked. */
    fun relink(ref: MediaRef, picked: Uri) {
        val project = _project.value ?: return
        viewModelScope.launch {
            _busy.value = true
            cuts.probe.keepAccess(picked)
            val next: Project? = when (ref.use) {
                MediaUse.VIDEO, MediaUse.PHOTO -> {
                    val probed = cuts.probe.visual(picked)
                    if (probed == null || probed.isImage != (ref.use == MediaUse.PHOTO)) null
                    else {
                        val kept = probed.copy(uri = cuts.importer.keep(picked, projectId))
                        val relinked = project.relinkVisual(ref.uri, kept)
                        // Sound that was detached from the old video comes from the new one too.
                        if (kept.hasAudio) relinked.relinkAudio(ref.uri, kept.uri, kept.sourceDurationUs) else relinked
                    }
                }
                MediaUse.AUDIO -> cuts.probe.audio(picked, AudioKind.MUSIC, 0)?.let { probed ->
                    project.relinkAudio(ref.uri, cuts.importer.keep(picked, projectId), probed.sourceDurationUs, probed.name)
                }
                MediaUse.IMAGE_LAYER -> cuts.probe.visual(picked)?.takeIf { it.isImage }?.let { probed ->
                    project.relinkImageLayer(ref.uri, cuts.importer.keep(picked, projectId), probed.width, probed.height)
                }
            }
            _busy.value = false
            if (next == null) say("That file can't stand in for it") else settleMissing(next)
        }
    }

    /** Gives up on the missing files and removes everything that used them. */
    fun removeMissing() {
        val project = _project.value ?: return
        settleMissing(project.withoutMedia(_missing.value.mapTo(HashSet()) { it.uri }))
    }

    private fun settleMissing(next: Project) {
        viewModelScope.launch {
            val updated = next.copy(updatedAt = System.currentTimeMillis())
            // Older undo steps still point at the files that are gone.
            undoStack.clear()
            redoStack.clear()
            _canUndo.value = false
            _canRedo.value = false
            _project.value = updated
            dropStaleSelection(updated)
            if (_playheadUs.value > updated.durationUs) _playheadUs.value = updated.durationUs
            _missing.value = findMissing(updated)
            scheduleSave()
            startPreview(updated)
        }
    }

    override fun onCleared() {
        if (_recording.value) recorder.stop()
        flush()
        engine.release()
    }

    companion object {
        private const val MAX_UNDO = 80
        private const val COALESCE_MS = 1_200L
        private const val SAVE_DELAY_MS = 600L
        private const val REBUILD_DELAY_MS = 90L
        private const val MAX_SUBTITLE_BYTES = 2 * 1024 * 1024
        private val styleJson = Json { ignoreUnknownKeys = true }
    }
}
