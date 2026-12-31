@file:OptIn(UnstableApi::class)

package com.cuts.editor.engine.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.cuts.editor.engine.LiveRender
import com.cuts.editor.engine.gainAt
import com.cuts.editor.model.volumeAt
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Volume and fade in/out for one clip.
 *
 * Media3 ships a GainProcessor, but it can only turn audio down. This one also boosts (up to
 * 200%, hard-limited so it cannot wrap around into noise) and reads its settings from the
 * [LiveRender] snapshot, so moving a volume slider is heard without rebuilding the player.
 */
class LiveGain(
    private val id: String,
    private val live: LiveRender,
    /** True for clips on the main track, false for clips on the audio lanes. */
    private val mainTrack: Boolean,
) : BaseAudioProcessor() {

    private var framesRead = 0L

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val format = inputAudioFormat
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val output = replaceOutputBuffer(bytes)

        var volume = 1f
        var fadeIn = 0L
        var fadeOut = 0L
        var duration = 0L
        val snapshot = live.snapshot
        val clip = if (mainTrack) snapshot.clips[id] else null
        val sound = if (mainTrack) null else snapshot.audio[id]
        if (clip != null) {
            volume = clip.gain
            fadeIn = clip.audioFadeInUs
            fadeOut = clip.audioFadeOutUs
            duration = clip.durationUs
        } else if (sound != null) {
            volume = sound.volume
            fadeIn = sound.fadeInUs
            fadeOut = sound.fadeOutUs
            duration = sound.durationUs
        }
        // Volume that changes over time is looked up block by block, below.
        val moving = clip?.volumeKeys?.isNotEmpty() == true || sound?.volumeKeys?.isNotEmpty() == true

        val channels = format.channelCount
        val sampleRate = format.sampleRate
        val isFloat = format.encoding == C.ENCODING_PCM_FLOAT
        var framesLeft = bytes / format.bytesPerFrame
        while (framesLeft > 0) {
            // The gain curve is smooth, so evaluating it once per small block is inaudible and
            // keeps this loop cheap.
            val block = min(framesLeft, BLOCK_FRAMES)
            val localUs = framesRead * 1_000_000L / sampleRate
            if (moving) {
                volume = clip?.volumeAt(localUs) ?: sound?.let { it.volumeAt(it.trimStartUs + localUs) } ?: volume
            }
            val gain = gainAt(volume, fadeIn, fadeOut, duration, localUs)
            val samples = block * channels
            if (isFloat) {
                for (i in 0 until samples) output.putFloat(inputBuffer.getFloat() * gain)
            } else if (gain == 1f) {
                for (i in 0 until samples) output.putShort(inputBuffer.getShort())
            } else {
                for (i in 0 until samples) {
                    val v = (inputBuffer.getShort() * gain).toInt()
                    output.putShort(max(Short.MIN_VALUE.toInt(), min(Short.MAX_VALUE.toInt(), v)).toShort())
                }
            }
            framesRead += block
            framesLeft -= block
        }
        output.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        val rate = inputAudioFormat.sampleRate
        framesRead = if (rate > 0) max(0L, streamMetadata.positionOffsetUs) * rate / 1_000_000L else 0L
    }

    override fun onReset() {
        framesRead = 0
    }

    private companion object {
        const val BLOCK_FRAMES = 64
    }
}
