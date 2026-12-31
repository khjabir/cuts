package com.cuts.editor.engine

import android.content.Context
import android.media.AudioFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.SharedMemory
import android.util.Log
import androidx.core.net.toUri
import com.cuts.editor.data.DeviceTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min

/** Why a clip could not be played backwards, in words fit for the screen. */
class ReverseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Plays a stretch of video backwards by writing a new file with its frames in the opposite order.
 *
 * A video file can only be decoded forwards, from a keyframe on. So the stretch is taken a group
 * of frames at a time, starting with the last group: decode the group forwards, keep its frames
 * in memory, hand them to the encoder back to front, move to the group before. Groups too long
 * to hold in memory are decoded more than once, keeping a different slice each time.
 *
 * Frames travel through ordinary memory here, not through the graphics chip as they do in
 * preview and export. That is slower, and it is the price of being able to hold them.
 */
class Reverser(
    private val context: Context,
    private val tier: DeviceTier,
    /** Memory for holding decoded frames. Tests shrink it to force the many-passes path. */
    private val budgetBytes: Long = if (tier == DeviceTier.LOW) 64L shl 20 else 128L shl 20,
) {

    data class Reversed(val file: File, val durationUs: Long, val hasAudio: Boolean, val frames: Int)

    /**
     * Writes [startUs, endUs) of [uri], backwards, to [out]. [onProgress] gets 0..1. Cancelling
     * the calling coroutine stops the work and removes the half-written file.
     */
    suspend fun reverse(uri: String, startUs: Long, endUs: Long, out: File, onProgress: (Float) -> Unit): Reversed =
        withContext(Dispatchers.Default) {
            if (endUs - startUs > MAX_LENGTH_US) {
                throw ReverseException("Clips up to a minute long can be reversed. Split or trim this one first.")
            }
            out.parentFile?.mkdirs()
            val sound = try {
                reverseSound(uri, startUs, endUs)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // A clip that plays backwards in silence beats one that can't be reversed at all.
                Log.w(TAG, "Sound could not be reversed; carrying on without it", e)
                null
            }
            var muxer: MediaMuxer? = null
            try {
                muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val (durationUs, frames) = reversePicture(uri, startUs, endUs, muxer, sound, onProgress)
                muxer.stop()
                Reversed(out, durationUs, sound != null, frames)
            } catch (e: Throwable) {
                out.delete()
                when (e) {
                    is kotlinx.coroutines.CancellationException, is ReverseException -> throw e
                    else -> {
                        Log.w(TAG, "Reverse failed", e)
                        throw ReverseException("This phone couldn't reverse that clip.", e)
                    }
                }
            } finally {
                runCatching { muxer?.release() }
            }
        }

    // ------------------------------------------------------------------------------------------
    // Picture

    private suspend fun reversePicture(
        uri: String,
        startUs: Long,
        endUs: Long,
        muxer: MediaMuxer,
        sound: EncodedSound?,
        onProgress: (Float) -> Unit,
    ): Pair<Long, Int> {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var store: FrameStore? = null
        try {
            extractor.setDataSource(context, uri.toUri(), null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")
            } ?: throw ReverseException("There is no picture in this clip to reverse.")
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)

            // Which frames exist, and where the keyframes are. This reads the file's index only.
            val wanted = ArrayList<Long>()
            val keyframes = ArrayList<Long>()
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var pastTheEnd = 0
            while (true) {
                val time = extractor.sampleTime
                if (time < 0) break
                val isKey = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                if (isKey) keyframes += time
                if (time in startUs until endUs) wanted += time
                // Frames are stored in the order they are decoded, which is not always the order
                // they are shown: a few that are shown before a keyframe can be stored after it.
                // So look a little way past the first keyframe beyond the end before stopping.
                if (pastTheEnd > 0 || (isKey && time >= endUs)) pastTheEnd++
                if (pastTheEnd > STORED_OUT_OF_ORDER) break
                if (!extractor.advance()) break
            }
            wanted.sort()
            keyframes.sort()
            if (wanted.isEmpty() || keyframes.isEmpty()) throw ReverseException("There is nothing in that stretch to reverse.")
            val lastTime = wanted.last()
            val frameUs = typicalGap(wanted)

            if (isHdr(format)) {
                // Ask the decoder for standard-range frames; without that this path can't read them.
                if (Build.VERSION.SDK_INT >= 31) format.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                else throw ReverseException("HDR clips can't be reversed on this version of Android.")
            }
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
            muxer.setOrientationHint(rotation)
            format.setInteger(MediaFormat.KEY_ROTATION, 0)

            decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(format, null, null, 0)
            decoder.start()

            val state = Writer(muxer, sound)
            // No group needs more room than its own frames, however generous the budget.
            val largestGroup = keyframes.indices.maxOf { g ->
                val until = keyframes.getOrNull(g + 1) ?: Long.MAX_VALUE
                wanted.count { it >= keyframes[g] && it < until }
            }
            var decoderHasOutput = false
            var done = 0

            // Groups of frames, last first. A group runs from one keyframe to the next.
            for (group in keyframes.indices.reversed()) {
                val from = keyframes[group]
                val until = keyframes.getOrNull(group + 1) ?: Long.MAX_VALUE
                val inGroup = wanted.filter { it >= from && it < until }
                if (inGroup.isEmpty()) continue

                var hi = inGroup.size
                while (hi > 0) {
                    coroutineContext.ensureActive()
                    val capacity = store?.capacity ?: Int.MAX_VALUE
                    val lo = max(0, hi - min(capacity, inGroup.size))
                    val sliceFrom = inGroup[lo]
                    val sliceTo = inGroup[hi - 1]

                    // Decode forwards from the keyframe, keeping the frames of this slice.
                    extractor.seekTo(from, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    // Flushing a decoder that has produced nothing yet makes some of them forget
                    // how the stream is set up; a fresh one needs no flush anyway.
                    if (decoderHasOutput) decoder.flush()
                    val kept = ArrayList<Long>()
                    store?.clear()
                    var inputDone = false
                    var sliceDone = false
                    val info = MediaCodec.BufferInfo()
                    while (!sliceDone) {
                        coroutineContext.ensureActive()
                        if (!inputDone) {
                            val index = decoder.dequeueInputBuffer(TIMEOUT_US)
                            if (index >= 0) {
                                val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                                if (size < 0) {
                                    decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                        val outIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                        if (outIndex >= 0) {
                            decoderHasOutput = true
                            val time = info.presentationTimeUs
                            val ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            if (info.size > 0 && time in sliceFrom..sliceTo) {
                                val image = decoder.getOutputImage(outIndex)
                                    ?: throw ReverseException("This phone's decoder can't hand over frames in a readable form.")
                                image.use {
                                    // The first frame of all says how big frames are, and so how
                                    // many fit in memory at once.
                                    val target = store ?: FrameStore.sizedFor(it, budgetBytes, largestGroup).also { made ->
                                        store = made
                                        encoder = startEncoder(made.width, made.height, frameUs, decoder!!.outputFormat)
                                    }
                                    // When full, the store drops its earliest frame, so a slice
                                    // too big to hold leaves its tail; the rest is the next slice.
                                    target.put(it, time, kept)
                                }
                            }
                            decoder.releaseOutputBuffer(outIndex, false)
                            // Frames come out in the order they are shown, so once the slice's
                            // last frame has passed there is nothing more to wait for.
                            if (time >= sliceTo || ended) sliceDone = true
                        }
                    }
                    val frames = store ?: throw ReverseException("The decoder produced no frames.")
                    if (kept.isEmpty()) throw ReverseException("The decoder skipped frames that were needed.")

                    // Hand them to the encoder back to front.
                    for (time in kept.sortedDescending()) {
                        coroutineContext.ensureActive()
                        state.encodeFrame(encoder!!, frames, time, lastTime - time)
                        done++
                        onProgress(done.toFloat() / wanted.size)
                    }
                    // Where the next slice ends: just before the earliest frame handled so far.
                    val earliest = kept.min()
                    hi = inGroup.indexOf(earliest).let { if (it < 0) lo else it }
                }
            }

            val running = encoder ?: throw ReverseException("The decoder produced no frames.")
            state.finish(running)
            // Frame times are whole microseconds, so thirty frames of a thirtieth of a second
            // add up to a hair under one second. When the result is that close to what was asked
            // for, report what was asked for, or the clip's length would change by a rounding.
            val covered = lastTime - wanted.first() + frameUs
            val asked = endUs - startUs
            return (if (kotlin.math.abs(covered - asked) <= 1_000) asked else covered) to done
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { extractor.release() }
            runCatching { store?.close() }
        }
    }

    private fun startEncoder(width: Int, height: Int, frameUs: Long, decoded: MediaFormat): MediaCodec {
        val frameRate = (1_000_000.0 / frameUs).toInt().coerceIn(1, 120)
        // Generous: this file is an ingredient of the final export, which compresses it again.
        val bitrate = (width.toLong() * height * frameRate * 0.2).toLong().coerceIn(4_000_000, 40_000_000).toInt()
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // Say what the colours mean, as the decoder reported them, or players have to guess.
            for (key in listOf(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.KEY_COLOR_RANGE, MediaFormat.KEY_COLOR_TRANSFER)) {
                if (decoded.containsKey(key)) setInteger(key, decoded.getInteger(key))
            }
        }
        return try {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                // Stay inside what this encoder says it can do; asking for more makes some fail
                // outright instead of doing their best.
                val limits = codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
                if (limits != null) {
                    if (!limits.isSizeSupported(width, height)) throw ReverseException("This phone's encoder can't take a ${width}×$height clip.")
                    format.setInteger(MediaFormat.KEY_BIT_RATE, limits.bitrateRange.clamp(bitrate))
                }
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
        } catch (e: ReverseException) {
            throw e
        } catch (e: Exception) {
            throw ReverseException("This phone's encoder can't take a ${width}×$height clip this way.", e)
        }
    }

    /** Feeds frames to the encoder and moves what it produces, with the sound, into the file. */
    private class Writer(private val muxer: MediaMuxer, private val sound: EncodedSound?) {
        private val info = MediaCodec.BufferInfo()
        private var pictureTrack = -1
        private var soundTrack = -1
        private var nextSound = 0

        fun encodeFrame(encoder: MediaCodec, frames: FrameStore, sourceTime: Long, outTime: Long) {
            while (true) {
                val index = encoder.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    val image = encoder.getInputImage(index) ?: error("The encoder gave no writable frame")
                    frames.writeTo(image, sourceTime)
                    encoder.queueInputBuffer(index, 0, frames.frameBytes, outTime, 0)
                    drain(encoder, untilEnd = false)
                    return
                }
                // No room yet: make some by taking finished frames out.
                drain(encoder, untilEnd = false)
            }
        }

        fun finish(encoder: MediaCodec) {
            while (true) {
                val index = encoder.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    encoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    break
                }
                drain(encoder, untilEnd = false)
            }
            drain(encoder, untilEnd = true)
            writeSoundUpTo(Long.MAX_VALUE)
        }

        private fun drain(encoder: MediaCodec, untilEnd: Boolean) {
            while (true) {
                val index = encoder.dequeueOutputBuffer(info, if (untilEnd) TIMEOUT_US else 0)
                when {
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        pictureTrack = muxer.addTrack(encoder.outputFormat)
                        if (sound != null) soundTrack = muxer.addTrack(sound.format)
                        muxer.start()
                    }
                    index >= 0 -> {
                        val buffer = encoder.getOutputBuffer(index)!!
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (info.size > 0 && !config && pictureTrack >= 0) {
                            buffer.position(info.offset).limit(info.offset + info.size)
                            muxer.writeSampleData(pictureTrack, buffer, info)
                            // Sound goes in alongside the picture it belongs with, so a player
                            // never has to hunt through the file for one or the other.
                            writeSoundUpTo(info.presentationTimeUs)
                        }
                        val ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        encoder.releaseOutputBuffer(index, false)
                        if (ended) return
                    }
                    untilEnd -> Unit          // Nothing yet; keep waiting for the end.
                    else -> return
                }
            }
        }

        private fun writeSoundUpTo(timeUs: Long) {
            val track = sound ?: return
            if (soundTrack < 0) return
            val sampleInfo = MediaCodec.BufferInfo()
            while (nextSound < track.samples.size && track.samples[nextSound].timeUs <= timeUs) {
                val sample = track.samples[nextSound++]
                sampleInfo.set(0, sample.data.size, sample.timeUs, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                muxer.writeSampleData(soundTrack, ByteBuffer.wrap(sample.data), sampleInfo)
            }
        }
    }

    /**
     * Holds decoded frames, each as a plain block of brightness followed by the two colour
     * planes at half size. Decoders and encoders lay the same picture out in different ways
     * (padding at the end of rows, colour planes woven together or apart), so frames are
     * unpicked into this one layout on the way in and re-woven on the way out.
     */
    private class FrameStore(val width: Int, val height: Int, val capacity: Int) {
        val frameBytes = width * height * 3 / 2
        // Memory from the system, not from the app's own heap: Android caps that heap at a few
        // hundred megabytes whatever the phone has, and a second of 1080p frames is a hundred.
        private val shared = SharedMemory.create("cuts-reverse", frameBytes * capacity)
        private val memory: ByteBuffer = shared.mapReadWrite()

        fun close() {
            SharedMemory.unmap(memory)
            shared.close()
        }
        private val slots = HashMap<Long, Int>()
        private val row = ByteArray(width * 2 + 16)
        private val packed = ByteArray(width)

        fun clear() = slots.clear()

        /** Stores [image]. If the store is full, the earliest frame makes way. */
        fun put(image: Image, timeUs: Long, kept: MutableList<Long>) {
            val slot = if (slots.size < capacity) slots.size else {
                val earliest = kept.min()
                kept.remove(earliest)
                slots.remove(earliest)!!
            }
            slots[timeUs] = slot
            kept += timeUs
            memory.position(slot * frameBytes)
            val crop = image.cropRect
            for (p in 0..2) {
                val plane = image.planes[p]
                val buffer = plane.buffer
                val shift = if (p == 0) 0 else 1
                val w = width shr shift
                val h = height shr shift
                val left = crop.left shr shift
                val top = crop.top shr shift
                for (y in 0 until h) {
                    val start = (top + y) * plane.rowStride + left * plane.pixelStride
                    buffer.position(start)
                    if (plane.pixelStride == 1) {
                        buffer.get(row, 0, w)
                        memory.put(row, 0, w)
                    } else {
                        val length = min((w - 1) * plane.pixelStride + 1, buffer.remaining())
                        buffer.get(row, 0, length)
                        for (x in 0 until w) packed[x] = row[x * plane.pixelStride]
                        memory.put(packed, 0, w)
                    }
                }
            }
        }

        fun writeTo(image: Image, timeUs: Long) {
            val slot = slots[timeUs] ?: error("Frame $timeUs is not in the store")
            memory.position(slot * frameBytes)
            for (p in 0..2) {
                val plane = image.planes[p]
                val buffer = plane.buffer
                val shift = if (p == 0) 0 else 1
                val w = width shr shift
                val h = height shr shift
                for (y in 0 until h) {
                    val start = y * plane.rowStride
                    if (plane.pixelStride == 1) {
                        memory.get(row, 0, w)
                        buffer.position(start)
                        buffer.put(row, 0, w)
                    } else {
                        // Woven planes share their memory: read the row, change only this
                        // plane's bytes, and put it back, or the other plane's are wiped.
                        memory.get(packed, 0, w)
                        val length = min((w - 1) * plane.pixelStride + 1, buffer.limit() - start)
                        buffer.position(start)
                        buffer.get(row, 0, length)
                        for (x in 0 until w) row[x * plane.pixelStride] = packed[x]
                        buffer.position(start)
                        buffer.put(row, 0, length)
                    }
                }
            }
        }

        companion object {
            fun sizedFor(image: Image, budgetBytes: Long, mostNeeded: Int): FrameStore {
                // Encoders want even sizes; a stray odd row or column is dropped.
                val width = image.cropRect.width() and 1.inv()
                val height = image.cropRect.height() and 1.inv()
                val frame = width.toLong() * height * 3 / 2
                val capacity = (budgetBytes / frame).toInt().coerceIn(2, 240).coerceAtMost(max(2, mostNeeded))
                return FrameStore(width, height, capacity)
            }
        }
    }

    private fun typicalGap(sortedTimes: List<Long>): Long {
        if (sortedTimes.size < 2) return 33_333
        val gaps = sortedTimes.zipWithNext { a, b -> b - a }.sorted()
        return gaps[gaps.size / 2].coerceIn(4_000, 1_000_000)
    }

    private fun isHdr(format: MediaFormat): Boolean {
        val transfer = if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) format.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else 0
        return transfer == MediaFormat.COLOR_TRANSFER_ST2084 || transfer == MediaFormat.COLOR_TRANSFER_HLG
    }

    // ------------------------------------------------------------------------------------------
    // Sound

    private class SoundSample(val data: ByteArray, val timeUs: Long)

    private class EncodedSound(val format: MediaFormat, val samples: List<SoundSample>)

    /** The stretch's sound, backwards, already compressed and waiting in memory; null if silent. */
    private suspend fun reverseSound(uri: String, startUs: Long, endUs: Long): EncodedSound? {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri.toUri(), null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            } ?: return null
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(format, null, null, 0)
            decoder.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floats = false
            var pcm = ShortArray(sampleRate * channels * 4)
            var count = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val index = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                        if (size < 0 || extractor.sampleTime > endUs) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val actual = decoder.outputFormat
                    sampleRate = actual.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = actual.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    floats = actual.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        actual.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (out >= 0) {
                    val buffer = decoder.getOutputBuffer(out)!!.order(ByteOrder.nativeOrder())
                    buffer.position(info.offset).limit(info.offset + info.size)
                    val moments = info.size / (if (floats) 4 else 2) / max(1, channels)
                    val asFloats = if (floats) buffer.asFloatBuffer() else null
                    val asShorts = if (floats) null else buffer.asShortBuffer()
                    for (i in 0 until moments) {
                        // Keep only what lies inside the stretch being reversed.
                        val time = info.presentationTimeUs + i * 1_000_000L / sampleRate
                        val inside = time in startUs until endUs
                        for (c in 0 until channels) {
                            val value = if (asFloats != null) (asFloats.get() * 32767f).toInt().coerceIn(-32768, 32767).toShort() else asShorts!!.get()
                            if (inside) {
                                if (count == pcm.size) pcm = pcm.copyOf(count * 2)
                                pcm[count++] = value
                            }
                        }
                    }
                    decoder.releaseOutputBuffer(out, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            val total = count / max(1, channels)
            if (total < sampleRate / 20) return null

            // Back to front, one moment (all its channels) at a time.
            for (i in 0 until total / 2) {
                val j = total - 1 - i
                for (c in 0 until channels) {
                    val a = pcm[i * channels + c]
                    pcm[i * channels + c] = pcm[j * channels + c]
                    pcm[j * channels + c] = a
                }
            }

            val encoderFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, if (channels == 1) 128_000 else 192_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(encoderFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val samples = ArrayList<SoundSample>()
            var outFormat: MediaFormat? = null
            var fed = 0
            var feedDone = false
            var encodeDone = false
            while (!encodeDone) {
                coroutineContext.ensureActive()
                if (!feedDone) {
                    val index = encoder.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val buffer = encoder.getInputBuffer(index)!!.order(ByteOrder.nativeOrder())
                        buffer.clear()
                        val room = buffer.capacity() / 2 / channels
                        val take = min(room, total - fed)
                        val timeUs = fed * 1_000_000L / sampleRate
                        if (take <= 0) {
                            encoder.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            feedDone = true
                        } else {
                            buffer.asShortBuffer().put(pcm, fed * channels, take * channels)
                            encoder.queueInputBuffer(index, 0, take * channels * 2, timeUs, 0)
                            fed += take
                        }
                    }
                }
                val out = encoder.dequeueOutputBuffer(info, TIMEOUT_US)
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    outFormat = encoder.outputFormat
                } else if (out >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val data = ByteArray(info.size)
                        encoder.getOutputBuffer(out)!!.apply { position(info.offset); get(data) }
                        samples += SoundSample(data, info.presentationTimeUs)
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) encodeDone = true
                    encoder.releaseOutputBuffer(out, false)
                }
            }
            val described = outFormat ?: return null
            return if (samples.isEmpty()) null else EncodedSound(described, samples)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private companion object {
        const val TAG = "Reverser"
        const val TIMEOUT_US = 10_000L
        const val MAX_LENGTH_US = 60_000_000L
        const val STORED_OUT_OF_ORDER = 16
    }
}
