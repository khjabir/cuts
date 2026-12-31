package com.cuts.editor.engine.speech

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.core.net.toUri
import kotlinx.coroutines.ensureActive
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.max

/**
 * Brings sound down to the one form speech models take: a single channel at 16,000 samples a
 * second. Each output sample is the average of the stretch of input it stands for, which keeps
 * the high frequencies that 16 kHz can't hold from folding back in as noise.
 *
 * Plain arithmetic, fed a sample at a time, so it can be tested without a phone.
 */
class Downsampler(inputRate: Int, private val emit: (Float) -> Unit) {
    private var step = max(1, inputRate).toDouble() / SpeechAudio.RATE
    private var boundary = step
    private var position = 0.0
    private var sum = 0.0

    fun setInputRate(rate: Int) {
        val fresh = max(1, rate).toDouble() / SpeechAudio.RATE
        if (fresh == step) return
        step = fresh
        boundary = position + step
        sum = 0.0
    }

    fun add(sample: Float) {
        // This input sample covers [position, position + 1) on the input's own clock; share it
        // between the output samples whose stretch it falls in.
        var left = 1.0
        while (left > 0.0) {
            val room = boundary - position
            if (room > left) {
                sum += sample * left
                position += left
                left = 0.0
            } else {
                sum += sample * room
                emit((sum / step).toFloat())
                sum = 0.0
                position += room
                left -= room
                boundary += step
            }
        }
    }
}

/** Reads the sound of a file as speech models want it. */
class SpeechAudio(private val context: Context) {

    /**
     * Decodes [startUs, endUs) of the sound in [uri] and hands it over in blocks of 16 kHz mono
     * samples, in order. Blocks are reused: copy what you keep. Returns false if the file has
     * no sound track.
     */
    suspend fun read(uri: String, startUs: Long, endUs: Long, onBlock: suspend (samples: FloatArray, count: Int) -> Unit): Boolean {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri.toUri(), null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            } ?: return false
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floats = false

            // A little spare room: sound slower than 16 kHz yields more than one sample per input.
            val block = FloatArray(BLOCK + 64)
            var filled = 0
            val down = Downsampler(sampleRate) { value -> if (filled < block.size) block[filled++] = value }

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                        if (size < 0 || extractor.sampleTime > endUs + GUARD_US) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val actual = codec.outputFormat
                    sampleRate = actual.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = actual.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    floats = actual.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        actual.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    down.setInputRate(sampleRate)
                } else if (out >= 0) {
                    val buffer = codec.getOutputBuffer(out)!!.order(ByteOrder.nativeOrder())
                    buffer.position(info.offset).limit(info.offset + info.size)
                    val moments = info.size / (if (floats) 4 else 2) / max(1, channels)
                    val asFloats = if (floats) buffer.asFloatBuffer() else null
                    val asShorts = if (floats) null else buffer.asShortBuffer()
                    for (i in 0 until moments) {
                        var mix = 0f
                        for (c in 0 until channels) mix += if (asFloats != null) asFloats.get() else asShorts!!.get() / 32768f
                        // Only what lies inside the stretch asked for.
                        val time = info.presentationTimeUs + i * 1_000_000L / sampleRate
                        if (time >= startUs && time < endUs) {
                            down.add(mix / max(1, channels))
                            if (filled >= BLOCK) {
                                onBlock(block, filled)
                                filled = 0
                            }
                        }
                    }
                    codec.releaseOutputBuffer(out, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            if (filled > 0) onBlock(block, filled)
            return true
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    companion object {
        const val RATE = 16_000
        private const val BLOCK = 4096
        private const val TIMEOUT_US = 10_000L
        private const val GUARD_US = 200_000L
    }
}
