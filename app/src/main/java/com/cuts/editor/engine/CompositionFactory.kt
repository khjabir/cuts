@file:OptIn(UnstableApi::class, ExperimentalApi::class)

package com.cuts.editor.engine

import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.SpeedParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.cuts.editor.engine.audio.LiveGain
import com.cuts.editor.engine.effects.BlurBackdrop
import com.cuts.editor.engine.effects.CaptionLane
import com.cuts.editor.engine.effects.ClipFinish
import com.cuts.editor.engine.effects.ClipPlacement
import com.cuts.editor.engine.effects.LiveColor
import com.cuts.editor.engine.effects.OverlayBitmaps
import com.cuts.editor.engine.effects.OverlayLane
import com.cuts.editor.model.AudioClip
import com.cuts.editor.model.Clip
import com.cuts.editor.model.ClipTiming
import com.cuts.editor.model.PixelSize
import com.cuts.editor.model.Project
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.hasCaptions
import com.cuts.editor.model.hasSpeedCurve
import com.cuts.editor.model.overlayLaneCount
import kotlin.math.max
import kotlin.math.min

/** How a composition should be rendered: the only thing that differs between preview and export. */
data class RenderConfig(
    val canvas: PixelSize,
    /** Caps the frame rate of video clips; null leaves the source rate alone. */
    val maxFrameRate: Int?,
    /** Spend extra GPU time on resampling quality. On for export, off for preview. */
    val highQuality: Boolean,
)

/**
 * Turns a [Project] into a Media3 [Composition].
 *
 * The same composition type feeds both the preview player and the exporter, which is what makes
 * the preview trustworthy: there is no second rendering path that could disagree with it.
 */
class CompositionFactory(private val bitmaps: OverlayBitmaps) {

    /**
     * [sourceOf] chooses the file each video clip is read from. The preview passes one that
     * swaps in lighter stand-in copies of heavy footage; export always reads the originals.
     */
    fun build(
        project: Project,
        live: LiveRender,
        config: RenderConfig,
        sourceOf: (Clip) -> String = Clip::uri,
    ): Composition? {
        if (project.clips.isEmpty()) return null
        val totalUs = project.durationUs
        if (totalUs <= 0) return null

        val sequences = ArrayList<EditedMediaItemSequence>()

        // Main track. Declaring both track types makes Media3 fill clips that have no sound
        // (stills, muted screen recordings) with silence, so the audio never drifts.
        sequences += EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO))
            .addItems(project.clips.map { clipItem(it, project, live, config, sourceOf(it)) })
            .build()

        // Audio lanes. Each lane becomes one sequence with silent gaps between its clips.
        project.audio.groupBy { it.lane }.toSortedMap().values.forEach { laneClips ->
            val builder = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
            var cursor = 0L
            var added = false
            for (clip in laneClips.sortedBy { it.startUs }) {
                val start = max(clip.startUs, cursor)
                val end = min(clip.endUs, totalUs)
                if (end - start < MIN_AUDIO_US) continue
                if (start > cursor) builder.addGap(start - cursor)
                builder.addItem(audioItem(clip, headCutUs = start - clip.startUs, lengthUs = end - start, live = live))
                cursor = end
                added = true
            }
            if (added) sequences += builder.build()
        }

        val overlayEffects = ArrayList<Effect>()
        val lanes = allocatedOverlayLanes(project)
        // Captions go on last, so they sit above every layer.
        val overlays: List<TextureOverlay> = List(lanes) { OverlayLane(it, live, bitmaps, project.ratio) } +
            (if (project.hasCaptions) listOf(CaptionLane(live, bitmaps, project.ratio)) else emptyList())
        if (overlays.isNotEmpty()) overlayEffects += OverlayEffect(overlays)

        return Composition.Builder(sequences)
            .setEffects(Effects(emptyList<AudioProcessor>(), overlayEffects))
            // Phones record HDR by default, but every target platform re-encodes to SDR and gets
            // the colours wrong more often than not. Tone-map once, here, where we control it.
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()
    }

    private fun clipItem(clip: Clip, project: Project, live: LiveRender, config: RenderConfig, source: String): EditedMediaItem {
        val mediaBuilder = MediaItem.Builder().setUri(source.toUri()).setMediaId(clip.id)
        if (clip.isImage) {
            mediaBuilder.setImageDurationMs(max(1, clip.durationUs / 1000))
            if (clip.mimeType.isNotBlank()) mediaBuilder.setMimeType(clip.mimeType)
        } else {
            mediaBuilder.setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionUs(clip.trimStartUs)
                    .setEndPositionUs(clip.trimEndUs)
                    .build(),
            )
        }

        val video = ArrayList<Effect>(4)
        video += LiveColor(clip.id, live)
        video += if (usesBlurBackdrop(project, clip)) BlurBackdrop(clip.id, live, config.canvas)
        else ClipPlacement(clip.id, live, config.canvas, config.highQuality)
        video += ClipFinish(clip.id, live)

        val audio = ArrayList<AudioProcessor>(1)
        if (clip.hasAudio && !clip.isImage) audio += LiveGain(clip.id, live, mainTrack = true)

        val item = EditedMediaItem.Builder(mediaBuilder.build()).setEffects(Effects(audio, video))
        if (clip.isImage) {
            item.setDurationUs(max(1, clip.durationUs))
            item.setFrameRate(config.maxFrameRate ?: STILL_FRAME_RATE)
        } else {
            item.setDurationUs(max(1, clip.sourceDurationUs))
            config.maxFrameRate?.let { item.setFrameRate(it) }
            if (clip.hasSpeedCurve) {
                // On a curve the sound follows the speed, like a record slowing down. Holding the
                // pitch would mean restarting the stretcher at every step of the curve.
                item.setSpeed(SpeedParameters(Stairs(clip.timing), /* shouldMaintainPitch = */ false))
            } else if (clip.speed != 1f) {
                item.setSpeed(SpeedParameters(ConstantSpeed(clip.speed), clip.keepPitch))
            }
        }
        return item.build()
    }

    private fun audioItem(clip: AudioClip, headCutUs: Long, lengthUs: Long, live: LiveRender): EditedMediaItem {
        val start = clip.trimStartUs + headCutUs
        val media = MediaItem.Builder()
            .setUri(clip.uri.toUri())
            .setMediaId(clip.id)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionUs(start)
                    .setEndPositionUs(start + lengthUs)
                    .build(),
            )
            .build()
        return EditedMediaItem.Builder(media)
            // Audio lanes can point at a video file (extracted audio); only its sound is wanted.
            .setRemoveVideo(true)
            .setDurationUs(max(1, clip.sourceDurationUs))
            .setEffects(Effects(listOf<AudioProcessor>(LiveGain(clip.id, live, mainTrack = false)), emptyList()))
            .build()
    }

    private class ConstantSpeed(private val speed: Float) : SpeedProvider {
        override fun getSpeed(timeUs: Long): Float = speed
        override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
    }

    /** A speed curve as the player wants it: one speed at a time, and when the next one starts. */
    private class Stairs(private val timing: ClipTiming) : SpeedProvider {
        override fun getSpeed(timeUs: Long): Float = timing.speedAtRel(timeUs)
        override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = timing.nextChangeAfterRel(timeUs).let { if (it < 0) C.TIME_UNSET else it }
    }

    companion object {
        private const val MIN_AUDIO_US = 20_000L
        private const val STILL_FRAME_RATE = 30
        private const val LANE_STEP = 4
        private const val MAX_GPU_OVERLAYS = 12

        fun usesBlurBackdrop(project: Project, clip: Clip): Boolean = project.background.blur

        /**
         * Lanes are handed out four at a time so that adding a caption to an existing project
         * usually finds a spare lane and doesn't force the player to be rebuilt.
         */
        fun allocatedOverlayLanes(project: Project): Int {
            val used = project.overlayLaneCount
            if (used == 0) return 0
            return min(MAX_GPU_OVERLAYS, ((used + LANE_STEP - 1) / LANE_STEP) * LANE_STEP)
        }

        /**
         * A fingerprint of everything that requires a new composition when it changes. Edits that
         * leave this untouched (colour, position, text, volume...) are applied live instead.
         */
        fun structureKey(project: Project, config: RenderConfig, sourceOf: (Clip) -> String = Clip::uri): String = buildString {
            append(config.canvas.width).append('x').append(config.canvas.height)
            append('|').append(config.maxFrameRate).append('|').append(config.highQuality)
            append('|').append(project.ratio).append('|').append(project.background.blur)
            append('|').append(allocatedOverlayLanes(project))
            // Whether there is a caption track at all. What the captions say is applied live.
            append('|').append(project.hasCaptions)
            for (c in project.clips) {
                append('|').append(c.id).append(',').append(sourceOf(c)).append(',')
                append(c.trimStartUs).append(',').append(c.trimEndUs).append(',')
                append(c.speed).append(',').append(c.keepPitch).append(',').append(c.hasAudio)
                if (c.hasSpeedCurve) append(',').append(c.speedCurve.hashCode())
            }
            for (a in project.audio.sortedWith(compareBy({ it.lane }, { it.startUs }))) {
                append('|').append(a.id).append(',').append(a.uri).append(',').append(a.lane).append(',')
                append(a.startUs).append(',').append(a.trimStartUs).append(',').append(a.trimEndUs)
            }
        }
    }
}
