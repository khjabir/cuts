@file:OptIn(UnstableApi::class, ExperimentalApi::class)

package com.cuts.editor.engine

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.CompositionPlayer
import com.cuts.editor.model.PixelSize
import com.cuts.editor.model.Project
import com.cuts.editor.model.durationUs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max
import kotlin.math.min

/**
 * The live preview. Wraps Media3's CompositionPlayer and decides, for every edit, whether the
 * player has to be rebuilt or whether updating the [LiveRender] snapshot and redrawing the
 * current frame is enough. The second path is what makes sliders feel instant.
 *
 * Must be used from the main thread.
 */
class PreviewEngine(
    context: Context,
    private val factory: CompositionFactory,
    /** Shorter side of the preview picture. Smaller on phones that are short of memory. */
    private val shortSide: Int = PREVIEW_SHORT_SIDE,
) {

    private val appContext = context.applicationContext
    private val live = LiveRender()

    private var player: CompositionPlayer? = null
    private var surfaceView: SurfaceView? = null
    private var structureKey: String? = null
    private var durationUs = 0L
    private var scrubbing = false
    private var wantsToPlay = false
    private var lastProject: Project? = null
    private var retriesLeft = MAX_RETRIES
    private val handler = Handler(Looper.getMainLooper())

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    /** Size the preview renders at; the canvas shape at a phone-friendly resolution. */
    var renderSize: PixelSize = PixelSize(shortSide, shortSide * 16 / 9)
        private set

    val positionUs: Long
        get() = player?.let { max(0L, it.currentPosition) * 1000 } ?: 0L

    /** False while there is no player, when [positionUs] has nothing to report. */
    val isLoaded: Boolean get() = player != null

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _isPlaying.value = isPlaying
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> retriesLeft = MAX_RETRIES
                Player.STATE_ENDED -> {
                    wantsToPlay = false
                    player?.pause()
                }
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Preview failed", error)
            val resumeAt = positionUs
            releasePlayer()
            // The usual cause is harmless: an old decoder took too long to shut down while a new
            // composition was being set. Starting a fresh player fixes that, so try before
            // telling anyone.
            val project = lastProject
            if (project != null && retriesLeft > 0) {
                retriesLeft--
                handler.post { if (player == null && lastProject === project) setProject(project, resumeAt) }
            } else {
                _error.value = error.errorCodeName
            }
        }
    }

    fun attach(view: SurfaceView) {
        surfaceView = view
        sizeSurface(view)
        player?.setVideoSurfaceView(view)
    }

    /**
     * Pins the surface's buffer to the render size. The view can then be laid out at any size
     * (it shrinks when a tool panel opens) and the system compositor does the scaling, for free.
     * It also means the preview never renders more pixels than it needs to on high-density
     * screens.
     */
    private fun sizeSurface(view: SurfaceView) {
        view.holder.setFixedSize(renderSize.width, renderSize.height)
    }

    fun detach(view: SurfaceView) {
        if (surfaceView === view) {
            player?.clearVideoSurfaceView(view)
            surfaceView = null
        }
    }

    /**
     * Chooses the file each clip is previewed from. The editor points this at lighter stand-in
     * copies of heavy footage when they exist.
     */
    var sourceOf: (com.cuts.editor.model.Clip) -> String = { it.uri }

    private fun configFor(project: Project) =
        RenderConfig(canvas = project.ratio.sizeFor(shortSide), maxFrameRate = null, highQuality = false)

    /** True when [project] can be shown without rebuilding the player. */
    fun canApplyLive(project: Project): Boolean =
        player != null && structureKey == CompositionFactory.structureKey(project, configFor(project), sourceOf)

    /**
     * Shows [project]. Cheap when only "live" properties changed; rebuilds the player when the
     * structure (clips, trims, speed, audio layout, canvas) changed, resuming at [positionUs].
     */
    fun setProject(project: Project, positionUs: Long) {
        lastProject = project
        live.snapshot = RenderSnapshot.of(project)
        durationUs = project.durationUs
        val config = configFor(project)
        if (config.canvas != renderSize) {
            renderSize = config.canvas
            surfaceView?.let(::sizeSurface)
        }
        val key = CompositionFactory.structureKey(project, config, sourceOf)

        if (key == structureKey && player != null) {
            redraw()
            return
        }

        val composition = factory.build(project, live, config, sourceOf)
        if (composition == null) {
            releasePlayer()
            return
        }
        val startUs = positionUs.coerceIn(0, max(0, durationUs - END_GUARD_US))
        val p = player ?: createPlayer()
        try {
            p.setComposition(composition, startUs / 1000)
            p.prepare()
            p.playWhenReady = wantsToPlay
            structureKey = key
            _error.value = null
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not set composition", e)
            _error.value = e.message ?: "Could not load the project"
            releasePlayer()
        }
    }

    private fun createPlayer(): CompositionPlayer {
        val created = CompositionPlayer.Builder(appContext)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            // Keeps the last decoded frame so effects can be re-run on it while paused.
            .experimentalSetEnableReplayableCache(true)
            .build()
        created.addListener(listener)
        surfaceView?.let { created.setVideoSurfaceView(it) }
        player = created
        return created
    }

    /** Re-runs the effect chain on the current frame, so paused edits show up immediately. */
    private fun redraw() {
        val p = player ?: return
        if (p.isPlaying) return
        try {
            p.experimentalRedrawLastFrame()
        } catch (e: RuntimeException) {
            p.seekTo(p.currentPosition)
        }
    }

    fun play() {
        val p = player
        if (p == null) {
            // Between a player failing and its replacement arriving there is nothing to start.
            // Remember the tap, so the replacement starts playing instead of the tap being lost.
            wantsToPlay = lastProject?.clips?.isNotEmpty() == true
            return
        }
        if (positionUs >= durationUs - END_GUARD_US) p.seekTo(0)
        wantsToPlay = true
        p.play()
    }

    fun pause() {
        val wasRunning = wantsToPlay
        wantsToPlay = false
        val p = player ?: return
        p.pause()
        // Playback follows the audio clock and the picture can trail it: by a frame normally, by
        // much more on a phone that cannot keep up. Landing on the exact position means a split
        // or a caption added after pausing goes where the picture says it will.
        if (wasRunning && !scrubbing) seekTo(positionUs)
    }

    fun seekTo(timeUs: Long) {
        val p = player ?: return
        p.seekTo(min(max(0L, timeUs), max(0L, durationUs - END_GUARD_US)) / 1000)
    }

    /** Call while the user drags the timeline; lets the player drop work to keep up. */
    fun setScrubbing(enabled: Boolean) {
        if (scrubbing == enabled) return
        scrubbing = enabled
        val p = player ?: return
        if (enabled) {
            wantsToPlay = false
            p.pause()
        }
        try {
            p.setScrubbingModeEnabled(enabled)
            // Leaving scrubbing mode counts as "play" inside Media3; we never want that.
            if (!enabled) p.pause()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Scrubbing mode unavailable", e)
        }
    }

    private fun releasePlayer() {
        player?.let {
            it.removeListener(listener)
            try {
                it.release()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Release failed", e)
            }
        }
        player = null
        structureKey = null
        scrubbing = false
        _isPlaying.value = false
    }

    fun release() {
        wantsToPlay = false
        lastProject = null
        handler.removeCallbacksAndMessages(null)
        releasePlayer()
    }

    companion object {
        private const val TAG = "PreviewEngine"
        private const val MAX_RETRIES = 2

        /** Preview resolution. 720p keeps every effect real-time on mid-range phones. */
        const val PREVIEW_SHORT_SIDE = 720

        /** Seeking to the exact end leaves nothing to draw, so stop one frame short. */
        private const val END_GUARD_US = 34_000L
    }
}
