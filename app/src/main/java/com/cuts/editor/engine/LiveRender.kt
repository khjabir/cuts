package com.cuts.editor.engine

import com.cuts.editor.model.AudioClip
import com.cuts.editor.model.CaptionStyle
import com.cuts.editor.model.Cue
import com.cuts.editor.model.Overlay
import com.cuts.editor.model.Project
import com.cuts.editor.model.Transition
import com.cuts.editor.model.clipBoundaries
import com.cuts.editor.model.cues
import com.cuts.editor.model.hasCaptions
import kotlin.math.min

/**
 * A frozen, pre-digested view of the project for the render threads.
 *
 * Rebuilding a Media3 composition tears down decoders, which is far too slow to do on every
 * slider tick. So the effects placed in the composition hold a [LiveRender] instead of fixed
 * numbers and look their parameters up here on each frame. Changing a colour, a position, a
 * volume or a caption then costs one pointer swap rather than a pipeline rebuild.
 */
class RenderSnapshot(
    val background: Int,
    val clips: Map<String, ClipRender>,
    /** Overlays grouped by lane and sorted by start time. */
    val lanes: List<List<Overlay>>,
    val audio: Map<String, AudioClip>,
    /** The captions in order, none overlapping; empty if they are switched off. */
    val cues: List<Cue> = emptyList(),
    val captionStyle: CaptionStyle = CaptionStyle(),
) {
    /** The caption on screen at [timeUs], found by halving: an hour of talk is hundreds of them. */
    fun cueAt(timeUs: Long): Cue? {
        var lo = 0
        var hi = cues.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cue = cues[mid]
            when {
                timeUs < cue.startUs -> hi = mid - 1
                timeUs >= cue.endUs -> lo = mid + 1
                else -> return cue
            }
        }
        return null
    }

    fun overlayAt(lane: Int, timeUs: Long): Overlay? {
        val items = lanes.getOrNull(lane) ?: return null
        for (o in items) {
            if (timeUs < o.startUs) return null
            if (timeUs < o.endUs) return o
        }
        return null
    }

    companion object {
        val EMPTY = RenderSnapshot(0xFF000000.toInt(), emptyMap(), emptyList(), emptyMap())

        fun of(project: Project): RenderSnapshot {
            val bounds = project.clipBoundaries()
            val clips = HashMap<String, ClipRender>(project.clips.size * 2)
            project.clips.forEachIndexed { i, clip ->
                val next = project.clips.getOrNull(i + 1)
                val prev = project.clips.getOrNull(i - 1)
                // A transition borrows half its length from each side of the cut, and never more
                // than half of the shorter clip, so two transitions can't collide inside one clip.
                val inUs = if (clip.transitionIn != Transition.NONE && prev != null)
                    min(clip.transitionUs / 2, min(clip.durationUs, prev.durationUs) / 2) else 0L
                val outUs = if (next != null && next.transitionIn != Transition.NONE)
                    min(next.transitionUs / 2, min(clip.durationUs, next.durationUs) / 2) else 0L
                clips[clip.id] = ClipRender(
                    startUs = bounds[i],
                    endUs = bounds[i + 1],
                    color = ColorGrade.combined(clip.filter, clip.filterStrength, clip.adjust).toGlMatrix(),
                    transform = clip.transform,
                    motion = clip.motion,
                    inTransition = if (inUs > 0) clip.transitionIn else Transition.NONE,
                    inUs = inUs,
                    outTransition = if (outUs > 0) next!!.transitionIn else Transition.NONE,
                    outUs = outUs,
                    gain = clip.effectiveVolume,
                    audioFadeInUs = clip.audioFadeInUs,
                    audioFadeOutUs = clip.audioFadeOutUs,
                    opacity = clip.opacity.coerceIn(0f, 1f),
                    keys = clip.keys,
                    volumeKeys = clip.volumeKeys,
                    // Only clips that move or change volume over time need the map.
                    timing = if (clip.isImage || (clip.keys.isEmpty() && clip.volumeKeys.isEmpty())) null else clip.timing,
                    keysFromStart = clip.isImage,
                    muted = clip.muted || !clip.hasAudio,
                )
            }
            val laneCount = (project.overlays.maxOfOrNull { it.lane } ?: -1) + 1
            val lanes = List(laneCount) { lane ->
                project.overlays.filter { it.lane == lane }.sortedBy { it.startUs }
            }
            return RenderSnapshot(
                background = project.background.color,
                clips = clips,
                lanes = lanes,
                audio = project.audio.associateBy { it.id },
                cues = if (project.captionStyle.visible && project.hasCaptions) project.cues() else emptyList(),
                captionStyle = project.captionStyle,
            )
        }
    }
}

/** The single mutable cell the render threads read from. */
class LiveRender(initial: RenderSnapshot = RenderSnapshot.EMPTY) {
    @Volatile
    var snapshot: RenderSnapshot = initial
}
