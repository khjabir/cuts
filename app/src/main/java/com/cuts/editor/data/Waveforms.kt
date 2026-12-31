package com.cuts.editor.data

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import android.util.LruCache
import androidx.core.net.toUri
import com.cuts.editor.engine.audio.LoudnessMeter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max

/**
 * The shape of a sound: how loud it is in each hundredth of a second.
 * [peaks] is for drawing (the tallest sample in each slot, 0 to 255). [bands] is for analysis: the
 * average energy in each slot for the bass, the middle and the treble separately. A kick drum
 * under a held chord barely moves the overall level but is plain to see in the bass alone.
 */
class Waveform(val peaks: ByteArray, val bands: List<FloatArray>) {
    val size: Int get() = peaks.size

    // Drawn relative to the file's own loudest moment, so a quiet recording still shows its
    // shape instead of a flat line.
    private val tallest: Int = peaks.maxOfOrNull { it.toInt() and 0xFF }?.coerceAtLeast(24) ?: 255

    /**
     * Height of the wave over [fromUs, toUs), from 0 to 1: the tallest slot in that stretch,
     * measured against the loudest moment of the whole file.
     */
    fun peakOver(fromUs: Long, toUs: Long): Float {
        val first = (fromUs / SLOT_US).toInt().coerceIn(0, peaks.size - 1)
        val last = ((toUs - 1) / SLOT_US).toInt().coerceIn(first, peaks.size - 1)
        var top = 0
        for (i in first..last) {
            val v = peaks[i].toInt() and 0xFF
            if (v > top) top = v
        }
        return (top.toFloat() / tallest).coerceAtMost(1f)
    }

    companion object {
        const val SLOT_US = 10_000L
        const val SLOTS_PER_SECOND = 100
    }
}

/**
 * Decodes audio once to learn its shape, then remembers it: in memory for the session and on disk
 * for next time. A three-minute song takes a second or two on a phone, so it is done in the
 * background and the timeline simply draws the wave when it arrives.
 */
class Waveforms(private val context: Context) {

    private val memory = LruCache<String, Waveform>(16)

    /** Lets go of shapes held in memory; they are still on disk and come back in an instant. */
    fun trim() = memory.evictAll()
    private val dir = File(context.cacheDir, "waves")
    // One decode at a time: two at once just fight over the processor.
    private val decoding = Mutex()

    suspend fun of(uri: String, sourceDurationUs: Long): Waveform? {
        val key = key(uri, sourceDurationUs)
        memory.get(key)?.let { return it }
        return decoding.withLock {
            memory.get(key) ?: withContext(Dispatchers.IO) {
                val file = File(dir, "$key.v2")
                val wave = read(file) ?: decode(uri)?.also { write(file, it) }
                wave?.also { memory.put(key, it) }
            }
        }
    }

    private fun key(uri: String, durationUs: Long): String =
        MessageDigest.getInstance("SHA-1").digest("$uri|$durationUs".toByteArray()).joinToString("") { "%02x".format(it) }

    private fun read(file: File): Waveform? = runCatching {
        if (!file.exists()) return null
        DataInputStream(file.inputStream().buffered()).use { input ->
            val count = input.readInt()
            if (count <= 0 || count > MAX_SLOTS) return null
            val peaks = ByteArray(count).also { input.readFully(it) }
            val bands = List(BANDS) { FloatArray(count) { (input.readShort().toInt() and 0xFFFF) / 65535f } }
            Waveform(peaks, bands)
        }
    }.getOrNull()

    private fun write(file: File, wave: Waveform) {
        runCatching {
            dir.mkdirs()
            DataOutputStream(file.outputStream().buffered()).use { out ->
                out.writeInt(wave.size)
                out.write(wave.peaks)
                wave.bands.forEach { band -> band.forEach { out.writeShort((it.coerceIn(0f, 1f) * 65535f).toInt()) } }
            }
        }
    }

    private suspend fun decode(uri: String): Waveform? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri.toUri(), null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            } ?: return null
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatPcm = false

            val meter = LoudnessMeter(sampleRate)

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone && meter.size < MAX_SLOTS) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(5_000)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index)!!
                        val read = extractor.readSampleData(buffer, 0)
                        if (read < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(index, 0, read, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, 5_000)
                when {
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val actual = codec.outputFormat
                        sampleRate = actual.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = actual.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = actual.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            actual.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        meter.setSampleRate(sampleRate)
                    }
                    out >= 0 -> {
                        val buffer = codec.getOutputBuffer(out)!!.order(ByteOrder.nativeOrder())
                        buffer.position(info.offset).limit(info.offset + info.size)
                        val frames = if (floatPcm) buffer.asFloatBuffer() else null
                        val shorts = if (floatPcm) null else buffer.asShortBuffer()
                        val total = (frames?.remaining() ?: shorts!!.remaining()) / max(1, channels)
                        for (f in 0 until total) {
                            // The loudest channel is what gets drawn; the average is what gets analysed.
                            var loudest = 0f
                            var mix = 0f
                            for (c in 0 until channels) {
                                val s = if (frames != null) frames.get() else shorts!!.get().toInt() / 32768f
                                mix += s
                                if (abs(s) > loudest) loudest = abs(s)
                            }
                            meter.add(mix / max(1, channels), loudest)
                        }
                        codec.releaseOutputBuffer(out, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            if (meter.size == 0) return null
            return Waveform(meter.peaks(), meter.bands())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Cuts", "Could not read the sound of $uri", e)
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private companion object {
        // Half an hour of sound. Longer files are drawn up to there.
        const val MAX_SLOTS = Waveform.SLOTS_PER_SECOND * 60 * 30
        const val BANDS = LoudnessMeter.BANDS
    }
}
